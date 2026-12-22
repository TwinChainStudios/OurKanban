package com.twinchainstudios.ourkanban.api.core;

import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;

/**
 * Who is calling and how, for the current request thread. Filled by {@link ApiRequestFilter}
 * for /v1 requests; for other requests {@link #current()} derives a WEB context from the
 * Spring Security principal.
 */
public final class ApiContext {

    public enum TokenType { SESSION, API_KEY, OAUTH }

    public Long userId;
    public String username;
    public TokenType tokenType = TokenType.SESSION;
    public Long apiKeyId;
    public Long grantId;                // the OAuth grant, for third-party apps
    public Set<String> scopes = Set.of();
    public Set<Long> keyProjectIds;     // null = unrestricted
    public Set<Long> keyWorkGroupIds;   // null = unrestricted
    public String source = "WEB";
    public String agent;
    public String agentReason;
    public String requestId;
    public String ip;
    public String userAgent;

    private static final ThreadLocal<ApiContext> CURRENT = new ThreadLocal<>();

    public static void set(ApiContext ctx) { CURRENT.set(ctx); }
    public static void clear() { CURRENT.remove(); }
    public static ApiContext peek() { return CURRENT.get(); }

    /** The explicit context, or one derived from the authenticated web user, or null. */
    public static ApiContext current() {
        ApiContext ctx = CURRENT.get();
        if (ctx != null) return ctx;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal p) {
            ApiContext web = new ApiContext();
            web.userId = p.getId();
            web.username = p.getUsername();
            return web;
        }
        return null;
    }

    public static ApiContext require() {
        ApiContext ctx = current();
        if (ctx == null || ctx.userId == null) {
            throw new ApiException(401, "unauthenticated", "Authentication required");
        }
        return ctx;
    }

    /** True for API keys and OAuth tokens, which are limited to their scopes. */
    public boolean isScoped() { return tokenType != TokenType.SESSION; }

    /** The rate-limit bucket this caller spends from. */
    public String rateBucket() {
        if (apiKeyId != null) return "key:" + apiKeyId;
        if (grantId != null) return "app:" + grantId;
        return "user:" + userId;
    }

    public boolean hasScope(String scope) {
        return tokenType == TokenType.SESSION || Scopes.satisfies(scopes, scope);
    }

    public void requireScope(String scope) {
        if (!hasScope(scope)) {
            throw new ApiException(403, "insufficient_scope", "This token lacks the `" + scope + "` scope")
                    .with("requiredScope", scope);
        }
    }

    public void checkProject(Long projectId, Long workGroupId) {
        if (keyProjectIds != null && !keyProjectIds.contains(projectId)) {
            throw ApiException.notFound("Project");
        }
        checkWorkGroup(workGroupId);
    }

    public void checkWorkGroup(Long workGroupId) {
        if (keyWorkGroupIds != null && workGroupId != null && !keyWorkGroupIds.contains(workGroupId)) {
            throw ApiException.notFound("Working group");
        }
    }
}
