package com.twinchainstudios.ourkanban.api.core;

import com.twinchainstudios.ourkanban.api.model.ApiKey;
import com.twinchainstudios.ourkanban.api.repo.ApiKeyRepo;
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
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Authenticates "Authorization: Bearer okb_..." API keys. Keys only work on /v1: the older
 * internal endpoints have no scope checks, so a key must never reach them.
 */
@Component
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String KEY_PREFIX = "okb_";

    private final ApiKeyRepo keys;
    private final UserRepository users;
    private final TransactionTemplate tx;

    public ApiKeyAuthFilter(ApiKeyRepo keys, UserRepository users, TransactionTemplate tx) {
        this.keys = keys;
        this.users = users;
        this.tx = tx;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer " + KEY_PREFIX)) {
            if (!ApiPaths.isApi(request)) {
                ApiPaths.problem(response, 401, "unauthenticated", "API keys can only be used with /api/v1");
                return;
            }
            String secret = header.substring(7).trim();
            Optional<ApiKey> key = resolve(secret);
            String ip = ApiPaths.clientIp(request);
            if (key.isEmpty()) {
                ApiPaths.problem(response, 401, "unauthenticated", "Invalid, expired or revoked API key");
                return;
            }
            ApiKey k = key.get();
            if (!ipAllowed(k, ip)) {
                ApiPaths.problem(response, 403, "forbidden", "This API key cannot be used from your IP address");
                return;
            }
            var user = users.findById(k.userId).filter(u -> !u.isDeleted());
            if (user.isEmpty()) {
                ApiPaths.problem(response, 401, "unauthenticated", "The owner of this API key no longer exists");
                return;
            }
            UserPrincipal principal = new UserPrincipal(user.get());
            var auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
            auth.setDetails(new ApiKeyPrincipal(k.id, Scopes.expand(J.csv(k.scopes)),
                    toLongs(k.projectIds, Ids.PROJECT), toLongs(k.workGroupIds, Ids.WORKGROUP)));
            SecurityContextHolder.getContext().setAuthentication(auth);
            touch(k, ip);
        }
        chain.doFilter(request, response);
    }

    private Optional<ApiKey> resolve(String secret) {
        String hash = Hashing.sha256(secret);
        Instant now = Instant.now();
        Optional<ApiKey> key = keys.findBySecretHash(hash);
        if (key.isEmpty()) {
            key = keys.findByPreviousSecretHash(hash)
                    .filter(k -> k.previousSecretExpiresAt != null && k.previousSecretExpiresAt.isAfter(now));
        }
        return key.filter(k -> k.revokedAt == null && (k.expiresAt == null || k.expiresAt.isAfter(now)));
    }

    private void touch(ApiKey k, String ip) {
        Instant now = Instant.now();
        if (k.lastUsedAt == null || Duration.between(k.lastUsedAt, now).toSeconds() > 60 || !ip.equals(k.lastUsedIp)) {
            tx.executeWithoutResult(s -> keys.findById(k.id).ifPresent(fresh -> {
                fresh.lastUsedAt = now;
                fresh.lastUsedIp = ip;
            }));
        }
    }

    static Set<Long> toLongs(String csv, String prefix) {
        if (csv == null || csv.isBlank()) return null;
        return J.csv(csv).stream().map(s -> Ids.tryDec(prefix, s)).filter(x -> x != null).collect(Collectors.toCollection(HashSet::new));
    }

    static boolean ipAllowed(ApiKey k, String ip) {
        var cidrs = J.csv(k.ipAllowlist);
        if (cidrs.isEmpty()) return true;
        for (String cidr : cidrs) {
            if (inCidr(ip, cidr)) return true;
        }
        return false;
    }

    static boolean inCidr(String ip, String cidr) {
        try {
            String[] parts = cidr.split("/");
            byte[] addr = InetAddress.getByName(ip).getAddress();
            byte[] net = InetAddress.getByName(parts[0]).getAddress();
            if (addr.length != net.length) return false;
            int bits = parts.length > 1 ? Integer.parseInt(parts[1]) : addr.length * 8;
            for (int i = 0; i < addr.length && bits > 0; i++, bits -= 8) {
                int mask = bits >= 8 ? 0xFF : (0xFF << (8 - bits)) & 0xFF;
                if ((addr[i] & mask) != (net[i] & mask)) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
