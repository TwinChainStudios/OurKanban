package com.twinchainstudios.ourkanban.api.core;

import com.twinchainstudios.ourkanban.api.model.ApiRequestLog;
import com.twinchainstudios.ourkanban.api.repo.ApiRequestLogRepo;
import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Runs after authentication for every /v1 request: assigns the request id, builds the
 * {@link ApiContext}, applies the per-token rate limit and logs API key usage.
 */
@Component
public class ApiRequestFilter extends OncePerRequestFilter {

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._:-]{1,100}");
    public static final int KEY_LIMIT = 600;
    private static final long WINDOW_MS = 60_000;

    private final ApiRequestLogRepo requestLog;
    private final Map<String, long[]> windows = new ConcurrentHashMap<>();

    public ApiRequestFilter(ApiRequestLogRepo requestLog) {
        this.requestLog = requestLog;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !ApiPaths.isApi(request);
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        long started = System.currentTimeMillis();
        ApiContext ctx = new ApiContext();
        String incoming = request.getHeader("X-Request-Id");
        ctx.requestId = incoming != null && SAFE_ID.matcher(incoming).matches()
                ? incoming : "req_" + Hashing.randomToken(20);
        ctx.source = "API";
        ctx.ip = ApiPaths.clientIp(request);
        ctx.userAgent = truncate(request.getHeader("User-Agent"), 500);
        ctx.agent = truncate(request.getHeader("OurKanban-Agent"), 200);
        ctx.agentReason = truncate(request.getHeader("OurKanban-Agent-Reason"), 500);
        response.setHeader("X-Request-Id", ctx.requestId);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal p) {
            ctx.userId = p.getId();
            ctx.username = p.getUsername();
            if (auth.getDetails() instanceof ApiKeyPrincipal k) {
                ctx.tokenType = ApiContext.TokenType.API_KEY;
                ctx.apiKeyId = k.keyId();
                ctx.scopes = k.scopes();
                ctx.keyProjectIds = k.projectIds();
                ctx.keyWorkGroupIds = k.workGroupIds();
            } else if (auth.getDetails() instanceof OAuthPrincipal o) {
                ctx.tokenType = ApiContext.TokenType.OAUTH;
                ctx.grantId = o.grantId();
                ctx.scopes = o.scopes();
                if (ctx.agent == null) ctx.agent = o.appName();
            }
            if (!consume(ctx.rateBucket(), 1, response)) {
                ApiPaths.problem(response, 429, "rate_limited", "Too many requests. Retry after the time in Retry-After.");
                return;
            }
        }

        ApiContext.set(ctx);
        try {
            chain.doFilter(request, response);
        } finally {
            ApiContext.clear();
            if (ctx.apiKeyId != null) {
                try {
                    ApiRequestLog log = new ApiRequestLog();
                    log.apiKeyId = ctx.apiKeyId;
                    log.method = request.getMethod();
                    log.path = truncate(ApiPaths.path(request), 500);
                    log.status = response.getStatus();
                    log.durationMs = System.currentTimeMillis() - started;
                    requestLog.save(log);
                } catch (Exception ignored) {
                    // usage statistics must never break a request
                }
            }
        }
    }

    /** Takes {@code cost} requests from the bucket's window and writes the RateLimit headers. */
    public boolean consume(String bucket, int cost, HttpServletResponse response) {
        int limit = KEY_LIMIT;
        long now = System.currentTimeMillis();
        if (windows.size() > 50_000) windows.values().removeIf(w -> now - w[0] > WINDOW_MS);
        long[] w = windows.computeIfAbsent(bucket, k -> new long[] {now, 0});
        synchronized (w) {
            if (now - w[0] >= WINDOW_MS) {
                w[0] = now;
                w[1] = 0;
            }
            w[1] += cost;
            long reset = Math.max(1, (w[0] + WINDOW_MS - now) / 1000);
            if (response != null) {
                response.setHeader("RateLimit-Limit", String.valueOf(limit));
                response.setHeader("RateLimit-Remaining", String.valueOf(Math.max(0, limit - w[1])));
                response.setHeader("RateLimit-Reset", String.valueOf(reset));
                if (w[1] > limit) response.setHeader("Retry-After", String.valueOf(reset));
            }
            return w[1] <= limit;
        }
    }

    public Map<String, Object> status(String bucket) {
        long[] w = windows.get(bucket);
        long used = w == null || System.currentTimeMillis() - w[0] >= WINDOW_MS ? 0 : w[1];
        return J.obj("limit", KEY_LIMIT, "remaining", Math.max(0, KEY_LIMIT - used), "windowSeconds", 60);
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
