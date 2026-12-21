package com.twinchainstudios.ourkanban.api.core;

import jakarta.servlet.http.HttpServletRequest;

import java.util.function.Supplier;

/** If-Match handling: the header carries the object's current {@code version}. */
public final class Concurrency {
    private Concurrency() {}

    public static void check(HttpServletRequest request, long current, Supplier<Object> currentView) {
        String header = request.getHeader("If-Match");
        if (header == null || header.isBlank() || header.trim().equals("*")) return;
        String v = header.trim().replace("W/", "").replace("\"", "");
        if (!v.equals(String.valueOf(current))) {
            throw new ApiException(412, "version_mismatch", "The object was changed since version " + v + "; current version is " + current)
                    .with("current", currentView.get());
        }
    }
}
