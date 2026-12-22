package com.twinchainstudios.ourkanban.configuration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Small in-memory, per-IP fixed-window rate limiter for the endpoints that are worth
 * abusing: credential guessing, account/email spam, and server-side link fetching.
 * Good enough for a single self-hosted instance; with several backends this would
 * need a shared store.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private record Rule(String name, String method, Pattern path, int maxRequests, Duration window) {}

    private static final List<Rule> RULES = List.of(
            new Rule("login", "POST", Pattern.compile("^/auth/login(/google)?$"), 10, Duration.ofMinutes(1)),
            new Rule("register", "POST", Pattern.compile("^/auth/register$"), 5, Duration.ofMinutes(10)),
            new Rule("resend", "POST", Pattern.compile("^/auth/resend-verification$"), 3, Duration.ofMinutes(10)),
            new Rule("password", "PATCH", Pattern.compile("^/auth/password$"), 5, Duration.ofMinutes(10)),
            new Rule("oauth-register", "POST", Pattern.compile("^/v1/oauth/register$"), 30, Duration.ofMinutes(10)),
            new Rule("oauth-token", "POST", Pattern.compile("^/v1/oauth/(token|revoke)$"), 120, Duration.ofMinutes(1)),
            new Rule("link-preview", "GET", Pattern.compile("^/projects/\\d+/blackboard/link-preview$"), 30, Duration.ofMinutes(1)));

    private static final int MAX_TRACKED_KEYS = 10_000;

    private static final class Window {
        long startedAt;
        int count;
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        for (Rule rule : RULES) {
            if (rule.method().equalsIgnoreCase(request.getMethod()) && rule.path().matcher(path).matches()) {
                if (!allow(rule, clientIp(request))) {
                    response.setStatus(429);
                    response.setHeader("Retry-After", String.valueOf(rule.window().toSeconds()));
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Too many attempts. Please wait a moment and try again.\"}");
                    return;
                }
                break;
            }
        }
        filterChain.doFilter(request, response);
    }

    private boolean allow(Rule rule, String ip) {
        long now = System.currentTimeMillis();
        long windowMs = rule.window().toMillis();
        if (windows.size() > MAX_TRACKED_KEYS) {
            windows.values().removeIf(w -> now - w.startedAt > Duration.ofMinutes(10).toMillis());
        }
        Window w = windows.computeIfAbsent(rule.name() + "|" + ip, k -> new Window());
        synchronized (w) {
            if (now - w.startedAt > windowMs) {
                w.startedAt = now;
                w.count = 0;
            }
            return ++w.count <= rule.maxRequests();
        }
    }

    /**
     * Behind nginx every request comes from the proxy's address, so X-Real-IP (set by
     * our nginx config) is used, but only when the direct peer is on a private network.
     * Otherwise anyone could spoof the header to dodge the limit.
     */
    private static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Real-IP");
        if (forwarded != null && !forwarded.isBlank() && isPrivate(remote)) {
            return forwarded.trim();
        }
        return remote;
    }

    private static boolean isPrivate(String ip) {
        try {
            InetAddress a = InetAddress.getByName(ip); // literal IP, no DNS lookup
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
