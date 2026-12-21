package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiPaths;
import com.twinchainstudios.ourkanban.api.core.Hashing;
import com.twinchainstudios.ourkanban.api.model.UserSession;
import com.twinchainstudios.ourkanban.api.repo.UserSessionRepo;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Remembers browser sessions (session JWTs) so users can list them; writes at most once a minute per token. */
@Service
public class SessionTracker {

    private final UserSessionRepo sessions;
    private final TransactionTemplate tx;
    private final Map<String, Long> lastWrite = new ConcurrentHashMap<>();

    public SessionTracker(UserSessionRepo sessions, TransactionTemplate tx) {
        this.sessions = sessions;
        this.tx = tx;
    }

    public void seen(Long userId, int tokenVersion, String token, HttpServletRequest request) {
        String hash = Hashing.sha256(token);
        long now = System.currentTimeMillis();
        Long last = lastWrite.get(hash);
        if (last != null && now - last < 60_000) return;
        lastWrite.put(hash, now);
        if (lastWrite.size() > 20_000) lastWrite.clear();
        try {
            tx.executeWithoutResult(s -> {
                UserSession us = sessions.findByTokenHash(hash).orElseGet(UserSession::new);
                us.userId = userId;
                us.tokenHash = hash;
                us.tokenVersion = tokenVersion;
                us.lastSeenAt = Instant.now();
                us.ip = ApiPaths.clientIp(request);
                String ua = request.getHeader("User-Agent");
                us.userAgent = ua == null ? null : ua.substring(0, Math.min(500, ua.length()));
                sessions.save(us);
            });
        } catch (Exception ignored) {
            // session bookkeeping must never block a request
        }
    }
}
