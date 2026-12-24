package com.twinchainstudios.ourkanban.api.core;

import com.twinchainstudios.ourkanban.api.model.IdempotencyRecord;
import com.twinchainstudios.ourkanban.api.repo.IdempotencyRepo;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StreamUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Idempotency-Key support for POST requests on /v1: the first response for a key is stored
 * for 24 h and replayed for retries with the same body.
 */
@Component
public class IdempotencyFilter extends OncePerRequestFilter {

    private final IdempotencyRepo repo;
    private final TransactionTemplate tx;

    public IdempotencyFilter(IdempotencyRepo repo, TransactionTemplate tx) {
        this.repo = repo;
        this.tx = tx;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !ApiPaths.isApi(request) || !"POST".equals(request.getMethod())
                || request.getHeader("Idempotency-Key") == null;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        ApiContext ctx = ApiContext.peek();
        String key = request.getHeader("Idempotency-Key").trim();
        if (ctx == null || ctx.userId == null) {
            chain.doFilter(request, response);
            return;
        }
        if (key.isEmpty() || key.length() > 255) {
            ApiPaths.problem(response, 400, "bad_request", "Idempotency-Key must be 1-255 characters");
            return;
        }
        boolean upload = ApiPaths.path(request).equals("/v1/files/import")
                || request.getContentType() != null && request.getContentType().startsWith("multipart/");
        byte[] body = upload ? new byte[0] : StreamUtils.copyToByteArray(request.getInputStream());
        String hash = Hashing.sha256(request.getMethod() + " " + ApiPaths.path(request) + "?" + request.getQueryString() + "\n"
                + new String(body, StandardCharsets.UTF_8));

        Optional<IdempotencyRecord> existing = repo.findByUserIdAndIdemKey(ctx.userId, key)
                .filter(r -> r.createdAt.isAfter(Instant.now().minus(Duration.ofHours(24))));
        if (existing.isPresent()) {
            IdempotencyRecord r = existing.get();
            if (!r.bodyHash.equals(hash)) {
                ApiPaths.problem(response, 422, "idempotency_key_reused", "This Idempotency-Key was used with a different request");
            } else if (!r.completed) {
                ApiPaths.problem(response, 409, "conflict", "A request with this Idempotency-Key is still in progress");
            } else {
                response.setStatus(r.status);
                if (r.contentType != null) response.setContentType(r.contentType);
                response.setHeader("Idempotent-Replayed", "true");
                if (r.responseBody != null) response.getOutputStream().write(r.responseBody.getBytes(StandardCharsets.UTF_8));
            }
            return;
        }

        Long recordId;
        try {
            recordId = tx.execute(s -> {
                repo.findByUserIdAndIdemKey(ctx.userId, key).ifPresent(repo::delete); // expired one
                repo.flush();
                IdempotencyRecord r = new IdempotencyRecord();
                r.userId = ctx.userId;
                r.idemKey = key;
                r.method = request.getMethod();
                r.path = ApiPaths.path(request);
                r.bodyHash = hash;
                return repo.saveAndFlush(r).id;
            });
        } catch (DataIntegrityViolationException e) {
            ApiPaths.problem(response, 409, "conflict", "A request with this Idempotency-Key is still in progress");
            return;
        }

        HttpServletRequest replayable = upload ? request : new CachedBodyRequest(request, body);
        ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
        boolean ok = false;
        try {
            chain.doFilter(replayable, wrapped);
            ok = true;
        } finally {
            int status = wrapped.getStatus();
            byte[] out = wrapped.getContentAsByteArray();
            wrapped.copyBodyToResponse();
            boolean keep = ok && status < 500;
            tx.executeWithoutResult(s -> repo.findById(recordId).ifPresent(r -> {
                if (!keep) {
                    repo.delete(r); // server errors may be retried with the same key
                    return;
                }
                r.completed = true;
                r.status = status;
                r.contentType = wrapped.getContentType();
                r.responseBody = new String(out, StandardCharsets.UTF_8);
            }));
        }
    }

    /** Lets the body be read again after hashing it. */
    static class CachedBodyRequest extends jakarta.servlet.http.HttpServletRequestWrapper {
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public jakarta.servlet.ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new jakarta.servlet.ServletInputStream() {
                public boolean isFinished() { return in.available() == 0; }
                public boolean isReady() { return true; }
                public void setReadListener(jakarta.servlet.ReadListener l) { }
                public int read() { return in.read(); }
                public int read(byte[] b, int off, int len) { return in.read(b, off, len); }
            };
        }

        @Override
        public java.io.BufferedReader getReader() {
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
