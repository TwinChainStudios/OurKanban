package com.twinchainstudios.ourkanban.api.core;

import com.twinchainstudios.ourkanban.api.model.OAuthGrant;
import com.twinchainstudios.ourkanban.api.model.OAuthToken;
import com.twinchainstudios.ourkanban.api.repo.OAuthGrantRepo;
import com.twinchainstudios.ourkanban.api.repo.OAuthTokenRepo;
import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

/**
 * Authenticates "Authorization: Bearer okat_..." OAuth access tokens. Like API keys they only
 * work on /v1, and a token issued for the MCP server works nowhere else.
 */
@Component
public class OAuthTokenFilter extends OncePerRequestFilter {

    private final OAuthTokenRepo tokens;
    private final OAuthGrantRepo grants;
    private final UserRepository users;
    private final OAuthUrls urls;
    private final TransactionTemplate tx;

    public OAuthTokenFilter(OAuthTokenRepo tokens, OAuthGrantRepo grants, UserRepository users, OAuthUrls urls, TransactionTemplate tx) {
        this.tokens = tokens;
        this.grants = grants;
        this.users = users;
        this.urls = urls;
        this.tx = tx;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer " + OAuthToken.ACCESS_PREFIX)) {
            if (!ApiPaths.isApi(request)) {
                ApiPaths.problem(response, 401, "unauthenticated", "OAuth tokens can only be used with /api/v1");
                return;
            }
            Instant now = Instant.now();
            OAuthGrant grant = tokens.findByTokenHash(Hashing.sha256(header.substring(7).trim()))
                    .filter(t -> !t.refresh && t.expiresAt.isAfter(now))
                    .flatMap(t -> grants.findById(t.grantId))
                    .filter(g -> g.revokedAt == null)
                    .orElse(null);
            var user = grant == null ? null : users.findById(grant.userId).filter(u -> !u.isDeleted()).orElse(null);
            if (user == null) {
                urls.challenge(request, response, true);
                ApiPaths.problem(response, 401, "unauthenticated", "Invalid, expired or revoked access token");
                return;
            }
            if (grant.resource != null && !OAuthUrls.isMcpPath(request)) {
                ApiPaths.problem(response, 403, "forbidden", "This access token was issued for the MCP server only");
                return;
            }
            UserPrincipal principal = new UserPrincipal(user);
            var auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
            auth.setDetails(new OAuthPrincipal(grant.id, grant.appName, Scopes.expandForApp(J.csv(grant.scopes))));
            SecurityContextHolder.getContext().setAuthentication(auth);
            if (grant.lastUsedAt == null || Duration.between(grant.lastUsedAt, now).toSeconds() > 60) {
                tx.executeWithoutResult(s -> grants.touch(grant.id, now));
            }
        }
        chain.doFilter(request, response);
    }
}
