package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiContext;
import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.Hashing;
import com.twinchainstudios.ourkanban.api.model.UploadLink;
import com.twinchainstudios.ourkanban.api.repo.ApiKeyRepo;
import com.twinchainstudios.ourkanban.api.repo.OAuthGrantRepo;
import com.twinchainstudios.ourkanban.api.repo.UploadLinkRepo;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

/**
 * One-time upload addresses. An MCP tool call can only carry text, so an agent asks for one of
 * these and sends the file to it with a plain HTTP request. The address is the only credential:
 * it is random, stored hashed, lasts a few minutes and can do nothing but upload that one file.
 */
@Service
public class UploadLinks {

    public static final Duration LIFETIME = Duration.ofMinutes(15);

    private final UploadLinkRepo links;
    private final UserRepository users;
    private final ApiKeyRepo keys;
    private final OAuthGrantRepo grants;

    public UploadLinks(UploadLinkRepo links, UserRepository users, ApiKeyRepo keys, OAuthGrantRepo grants) {
        this.links = links;
        this.users = users;
        this.keys = keys;
        this.grants = grants;
    }

    /** Saves the link for the current caller and returns its token, which is not kept. */
    public String create(UploadLink link) {
        ApiContext c = ApiContext.require();
        String token = Hashing.randomToken(43);
        link.tokenHash = Hashing.sha256(token);
        link.userId = c.userId;
        link.apiKeyId = c.apiKeyId;
        link.grantId = c.grantId;
        link.source = c.source;
        link.agent = c.agent;
        link.expiresAt = Instant.now().plus(LIFETIME);
        links.save(link);
        return token;
    }

    /**
     * Uses up a link and makes the rest of the request run as whoever asked for it, limited to
     * uploading. If the request fails, the transaction gives the link back.
     */
    public UploadLink open(String token) {
        Instant now = Instant.now();
        UploadLink link = links.findByTokenHash(Hashing.sha256(token)).filter(l -> l.expiresAt.isAfter(now)).orElseThrow(UploadLinks::invalid);
        User user = users.findById(link.userId).filter(u -> !u.isDeleted()).orElseThrow(UploadLinks::invalid);
        // Revoking a key or disconnecting an app also stops the links it asked for.
        if (link.apiKeyId != null && keys.findById(link.apiKeyId)
                .filter(k -> k.revokedAt == null && (k.expiresAt == null || k.expiresAt.isAfter(now))).isEmpty()) throw invalid();
        if (link.grantId != null && grants.findById(link.grantId).filter(g -> g.revokedAt == null).isEmpty()) throw invalid();
        if (links.claim(link.id, now) == 0) throw invalid();

        ApiContext c = ApiContext.peek();
        c.userId = user.getId();
        c.username = user.getUsername();
        c.apiKeyId = link.apiKeyId;
        c.grantId = link.grantId;
        c.tokenType = link.grantId != null ? ApiContext.TokenType.OAUTH
                : link.apiKeyId != null ? ApiContext.TokenType.API_KEY : ApiContext.TokenType.SESSION;
        c.scopes = Set.of("files:read", "files:write");
        c.source = link.source;
        c.agent = link.agent;
        return link;
    }

    public int purge(Instant now) {
        return links.purge(now);
    }

    private static ApiException invalid() {
        return new ApiException(403, "invalid_upload_link", "This upload link is invalid, has expired or was already used. Ask for a new one.");
    }
}
