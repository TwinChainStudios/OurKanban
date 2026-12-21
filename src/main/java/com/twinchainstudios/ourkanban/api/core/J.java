package com.twinchainstudios.ourkanban.api.core;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Small helpers to build JSON-shaped responses and handle comma-separated values. */
public final class J {
    private J() {}

    /** Ordered map from alternating key/value pairs. */
    public static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    public static List<String> csv(String value) {
        if (value == null || value.isBlank()) return List.of();
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    public static Set<String> csvSet(String value) {
        return new java.util.LinkedHashSet<>(csv(value));
    }

    public static String joinCsv(Collection<?> values) {
        if (values == null || values.isEmpty()) return null;
        return values.stream().map(String::valueOf).collect(Collectors.joining(","));
    }
}
