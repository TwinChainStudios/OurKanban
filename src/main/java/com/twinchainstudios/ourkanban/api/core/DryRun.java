package com.twinchainstudios.ourkanban.api.core;

import org.springframework.http.ResponseEntity;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.util.Map;

/**
 * ?dryRun=true: the endpoint runs normally inside its transaction, then the transaction is
 * rolled back, so validation, permission checks and the computed result are real but
 * nothing is stored, logged or published.
 */
public final class DryRun {
    private DryRun() {}

    public static ResponseEntity<Object> finish(boolean dryRun, int status, Object body) {
        if (!dryRun) {
            return status == 204 ? ResponseEntity.noContent().build() : ResponseEntity.status(status).body(body);
        }
        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        Object out = body != null ? body : Map.of();
        if (out instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked")
            Map<String, Object> copy = new java.util.LinkedHashMap<>((Map<String, Object>) m);
            copy.put("dryRun", true);
            out = copy;
        }
        return ResponseEntity.status(status == 204 ? 200 : status).header("OurKanban-Dry-Run", "true").body(out);
    }
}
