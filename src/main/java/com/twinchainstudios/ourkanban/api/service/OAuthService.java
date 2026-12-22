package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiContext;
import com.twinchainstudios.ourkanban.api.core.Hashing;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.model.OAuthCode;
import com.twinchainstudios.ourkanban.api.model.OAuthGrant;
import com.twinchainstudios.ourkanban.api.model.OAuthToken;
import com.twinchainstudios.ourkanban.api.repo.OAuthClientRepo;
import com.twinchainstudios.ourkanban.api.repo.OAuthCodeRepo;
import com.twinchainstudios.ourkanban.api.repo.OAuthGrantRepo;
import com.twinchainstudios.ourkanban.api.repo.OAuthTokenRepo;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

/** Issues, refreshes and revokes the codes and tokens of third-party apps. */
@Service
@Transactional
public class OAuthService {

    static final Duration CODE_TTL = Duration.ofMinutes(5);
    static final Duration ACCESS_TTL = Duration.ofHours(1);
    /** Renewed on every refresh, so only an unused connection expires. */
    static final Duration REFRESH_TTL = Duration.ofDays(60);
    /** A client that lost the response of a refresh may retry it for this long. */
    static final Duration REFRESH_RETRY = Duration.ofSeconds(60);

    /** Either a token response or an OAuth error; errors are returned so that revocations still commit. */
    public record Outcome(Map<String, Object> tokens, String error, String description) {
        static Outcome fail(String error, String description) { return new Outcome(null, error, description); }
    }

    private final OAuthGrantRepo grants;
    private final OAuthCodeRepo codes;
    private final OAuthTokenRepo tokens;
    private final OAuthClientRepo clientRepo;
    private final OAuthClients clients;
    private final UserRepository users;
    private final ActivityService activity;

    public OAuthService(OAuthGrantRepo grants, OAuthCodeRepo codes, OAuthTokenRepo tokens, OAuthClientRepo clientRepo,
                        OAuthClients clients, UserRepository users, ActivityService activity) {
        this.grants = grants;
        this.codes = codes;
        this.tokens = tokens;
        this.clientRepo = clientRepo;
        this.clients = clients;
        this.users = users;
        this.activity = activity;
    }

    /** Records the user's consent and returns the authorization code for the app. */
    public String approve(OAuthClients.Client client, String redirectUri, String challenge, String scopes, String resource) {
        OAuthGrant g = new OAuthGrant();
        g.userId = ApiContext.require().userId;
        g.appName = client.name();
        g.clientId = client.id();
        g.scopes = scopes;
        g.resource = resource;
        grants.save(g);
        clients.used(client.id());

        String code = "okac_" + Hashing.randomToken(43);
        OAuthCode c = new OAuthCode();
        c.codeHash = Hashing.sha256(code);
        c.grantId = g.id;
        c.redirectUri = redirectUri;
        c.codeChallenge = challenge;
        c.expiresAt = Instant.now().plus(CODE_TTL);
        codes.save(c);
        activity.event("app.authorized").subject("OAUTH_APP", Ids.enc(Ids.GRANT, g.id), g.appName)
                .data(J.obj("scopes", J.csv(g.scopes))).save();
        return code;
    }

    /** @param redirectUri optional in OAuth 2.1, but checked when sent. */
    public Outcome exchange(String code, String clientId, String redirectUri, String verifier) {
        Instant now = Instant.now();
        OAuthCode c = codes.findByCodeHash(Hashing.sha256(code)).orElse(null);
        OAuthGrant g = c == null ? null : grants.findById(c.grantId).orElse(null);
        if (g == null || !g.clientId.equals(clientId) || redirectUri != null && !c.redirectUri.equals(redirectUri)
                || !Hashing.safeEquals(c.codeChallenge, s256(verifier))) {
            return Outcome.fail("invalid_grant", "The code is not valid for this client, redirect_uri and code_verifier");
        }
        if (codes.claim(c.id, now) == 0) {
            g.revokedAt = now; // the code was used twice, so one of the two uses was not the app
            return Outcome.fail("invalid_grant", "The code was already used");
        }
        if (c.expiresAt.isBefore(now) || !usable(g)) return Outcome.fail("invalid_grant", "The code has expired");
        return issue(g);
    }

    public Outcome refresh(String refreshToken, String clientId) {
        Instant now = Instant.now();
        OAuthToken t = tokens.findByTokenHash(Hashing.sha256(refreshToken)).filter(x -> x.refresh).orElse(null);
        OAuthGrant g = t == null ? null : grants.findById(t.grantId).orElse(null);
        if (g == null || !g.clientId.equals(clientId) || t.expiresAt.isBefore(now) || !usable(g)) {
            return Outcome.fail("invalid_grant", "The refresh token is invalid, expired or revoked");
        }
        if (t.usedAt != null && t.usedAt.plus(REFRESH_RETRY).isBefore(now)) {
            g.revokedAt = now; // an old token came back: it may have been stolen
            return Outcome.fail("invalid_grant", "The refresh token was already used");
        }
        if (t.usedAt == null) t.usedAt = now;
        return issue(g);
    }

    /** RFC 7009: revoking either token ends the whole connection; unknown tokens are ignored. */
    public void revoke(String token, String clientId) {
        tokens.findByTokenHash(Hashing.sha256(token)).flatMap(t -> grants.findById(t.grantId))
                .filter(g -> g.revokedAt == null && g.clientId.equals(clientId))
                .ifPresent(g -> g.revokedAt = Instant.now());
    }

    public void revokeAll(Long userId) {
        grants.revokeAll(userId, Instant.now());
    }

    public void purge(Instant now) {
        codes.purge(now.minus(Duration.ofDays(1)));
        tokens.purge(now);
        grants.endDead(now.minus(Duration.ofDays(1)), now);
        clientRepo.purgeUnused(now.minus(Duration.ofDays(30)));
    }

    private boolean usable(OAuthGrant g) {
        return g.revokedAt == null && users.findById(g.userId).filter(u -> !u.isDeleted()).isPresent();
    }

    private Outcome issue(OAuthGrant g) {
        String access = create(g, false, OAuthToken.ACCESS_PREFIX, ACCESS_TTL);
        String refresh = create(g, true, OAuthToken.REFRESH_PREFIX, REFRESH_TTL);
        return new Outcome(J.obj("access_token", access, "token_type", "Bearer", "expires_in", ACCESS_TTL.toSeconds(),
                "refresh_token", refresh, "scope", String.join(" ", J.csv(g.scopes))), null, null);
    }

    private String create(OAuthGrant g, boolean refresh, String prefix, Duration ttl) {
        String value = prefix + Hashing.randomToken(43);
        OAuthToken t = new OAuthToken();
        t.grantId = g.id;
        t.refresh = refresh;
        t.tokenHash = Hashing.sha256(value);
        t.expiresAt = Instant.now().plus(ttl);
        tokens.save(t);
        return value;
    }

    /** The PKCE S256 transformation. */
    public static String s256(String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
