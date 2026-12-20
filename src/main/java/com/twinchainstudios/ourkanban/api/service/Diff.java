package com.twinchainstudios.ourkanban.api.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Collects field changes as { field: { from, to } } for the activity log. */
public final class Diff {
    private final Map<String, Object> changes = new LinkedHashMap<>();

    public Diff put(String field, Object from, Object to) {
        if (!Objects.equals(from == null ? null : String.valueOf(from), to == null ? null : String.valueOf(to))) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("from", from);
            c.put("to", to);
            changes.put(field, c);
        }
        return this;
    }

    public boolean isEmpty() { return changes.isEmpty(); }

    public Map<String, Object> map() { return changes; }
}
