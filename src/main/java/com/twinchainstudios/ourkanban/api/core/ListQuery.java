package com.twinchainstudios.ourkanban.api.core;

import jakarta.servlet.http.HttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Standard list parameters (limit, cursor, sort, count, expand) and the cursor page
 * envelope { data, nextCursor, hasMore, totalCount }.
 */
public final class ListQuery {
    public final int limit;
    public final int offset;
    public final List<String> sort;
    public final boolean count;
    public final Set<String> expand;
    private final HttpServletRequest request;

    private ListQuery(HttpServletRequest request) {
        this.request = request;
        String l = request.getParameter("limit");
        int lim = 50;
        if (l != null) {
            try {
                lim = Integer.parseInt(l);
            } catch (NumberFormatException e) {
                throw ApiException.badRequest("limit must be an integer");
            }
        }
        if (lim < 1 || lim > 200) throw ApiException.badRequest("limit must be between 1 and 200");
        this.limit = lim;
        this.offset = decodeCursor(request.getParameter("cursor"));
        this.sort = J.csv(request.getParameter("sort"));
        this.count = "true".equalsIgnoreCase(request.getParameter("count"));
        this.expand = J.csvSet(request.getParameter("expand"));
    }

    public static ListQuery of(HttpServletRequest request) {
        return new ListQuery(request);
    }

    public String param(String name) {
        String v = request.getParameter(name);
        return v == null || v.isBlank() ? null : v.trim();
    }

    public List<String> params(String name) {
        String[] all = request.getParameterValues(name);
        List<String> out = new ArrayList<>();
        if (all != null) for (String v : all) out.addAll(J.csv(v));
        return out;
    }

    public Boolean bool(String name) {
        String v = param(name);
        if (v == null) return null;
        if (!v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) throw ApiException.badRequest(name + " must be true or false");
        return Boolean.parseBoolean(v);
    }

    public static int decodeCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) return 0;
        try {
            String s = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (!s.startsWith("o:")) throw new IllegalArgumentException();
            return Math.max(0, Integer.parseInt(s.substring(2)));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Invalid cursor");
        }
    }

    public static String encodeCursor(int offset) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(("o:" + offset).getBytes(StandardCharsets.UTF_8));
    }

    /** Sorts with the allowed comparators, then cuts the requested page and maps it. */
    public <T> Map<String, Object> page(List<T> items, Map<String, Comparator<T>> sorts, Function<T, Object> mapper) {
        List<T> list = new ArrayList<>(items);
        Comparator<T> cmp = null;
        for (String s : sort) {
            boolean desc = s.startsWith("-");
            String key = desc ? s.substring(1) : s;
            Comparator<T> c = sorts.get(key);
            if (c == null) throw ApiException.badRequest("Cannot sort by `" + key + "`. Allowed: " + String.join(", ", sorts.keySet()));
            if (desc) c = c.reversed();
            cmp = cmp == null ? c : cmp.thenComparing(c);
        }
        if (cmp != null) list.sort(cmp);
        int from = Math.min(offset, list.size());
        int to = Math.min(from + limit, list.size());
        List<Object> data = list.subList(from, to).stream().map(mapper).toList();
        boolean more = to < list.size();
        Map<String, Object> out = J.obj("data", data, "nextCursor", more ? encodeCursor(to) : null, "hasMore", more);
        if (count) out.put("totalCount", list.size());
        return out;
    }

    public static <T> Comparator<T> by(Function<T, ? extends Comparable> key) {
        @SuppressWarnings({"unchecked", "rawtypes"})
        Comparator<T> c = Comparator.comparing((Function) key, Comparator.nullsLast(Comparator.naturalOrder()));
        return c;
    }

    /** Envelope for a non-paginated list. */
    public static Map<String, Object> all(List<?> data) {
        return J.obj("data", data, "nextCursor", null, "hasMore", false);
    }
}
