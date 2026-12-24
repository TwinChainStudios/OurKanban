package com.twinchainstudios.ourkanban.api.core;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class Scopes {
    private Scopes() {}

    public static final List<String> AREAS = List.of(
            "profile", "workgroups", "projects", "members", "tasks", "events", "blackboard", "files", "notifications");

    public static final Set<String> ALL;

    static {
        Set<String> all = new HashSet<>();
        for (String a : AREAS) {
            all.add(a + ":read");
            all.add(a + ":write");
        }
        all.addAll(List.of("activity:read", "webhooks:manage", "keys:manage", "admin", "read", "write"));
        ALL = Set.copyOf(all);
    }

    /** Expands the "read" / "write" shortcuts into concrete scopes. */
    public static Set<String> expand(Iterable<String> granted) {
        Set<String> out = new HashSet<>();
        for (String s : granted) {
            out.add(s);
            if (s.equals("read") || s.equals("write")) {
                for (String a : AREAS) out.add(a + ":read");
                out.add("activity:read");
            }
            if (s.equals("write")) {
                for (String a : AREAS) out.add(a + ":write");
            }
            if (s.endsWith(":write")) out.add(s.replace(":write", ":read"));
        }
        return out;
    }

    /**
     * What a third-party app gets for "read" / "write". The limits are a decision of the project's
     * owner, not something left to do: see CLAUDE.md. Unlike an API key, an app can never
     * change the account itself (password, sessions), so profile:write is left out. The
     * shortcuts are removed too, so that expanding the result again adds nothing.
     */
    public static Set<String> expandForApp(Iterable<String> granted) {
        Set<String> out = expand(granted);
        out.removeAll(Set.of("read", "write", "profile:write"));
        return out;
    }

    public static boolean satisfies(Set<String> expanded, String required) {
        if (required.equals("any") || required.equals("public")) return true;
        if (required.equals("read")) return expanded.stream().anyMatch(s -> s.endsWith(":read"));
        return expanded.contains(required);
    }
}
