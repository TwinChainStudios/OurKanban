package com.twinchainstudios.ourkanban.api.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A JSON request body read with JSON Merge Patch semantics: a missing field is left alone,
 * an explicit null clears it. Also used for POST bodies for uniform validation errors.
 */
public final class Patch {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final JsonNode node;

    public Patch(JsonNode node) {
        if (node != null && !node.isNull() && !node.isObject()) {
            throw ApiException.badRequest("The request body must be a JSON object");
        }
        this.node = node == null || node.isNull() ? MAPPER.createObjectNode() : node;
    }

    public static Patch of(Map<String, Object> map) {
        return new Patch(MAPPER.valueToTree(map));
    }

    public JsonNode raw() { return node; }

    public boolean has(String f) { return node.has(f); }

    public boolean isNull(String f) { return node.has(f) && node.get(f).isNull(); }

    public JsonNode get(String f) { return node.has(f) ? node.get(f) : NullNode.getInstance(); }

    public String str(String f) {
        JsonNode v = node.get(f);
        if (v == null || v.isNull()) return null;
        if (!v.isTextual() && !v.isNumber() && !v.isBoolean()) throw ApiException.invalid(f, "type", "must be a string");
        return v.asText();
    }

    public String requireStr(String f) {
        String s = str(f);
        if (s == null || s.isBlank()) throw ApiException.invalid(f, "blank", "must not be blank");
        return s.trim();
    }

    public String str(String f, int maxLen) {
        String s = str(f);
        if (s != null && s.length() > maxLen) throw ApiException.invalid(f, "too_long", "must be at most " + maxLen + " characters");
        return s;
    }

    public Integer integer(String f) {
        JsonNode v = node.get(f);
        if (v == null || v.isNull()) return null;
        if (!v.canConvertToInt() && !(v.isTextual() && v.asText().matches("-?\\d+"))) throw ApiException.invalid(f, "type", "must be an integer");
        return v.isTextual() ? Integer.parseInt(v.asText()) : v.asInt();
    }

    public Double num(String f) {
        JsonNode v = node.get(f);
        if (v == null || v.isNull()) return null;
        if (!v.isNumber()) throw ApiException.invalid(f, "type", "must be a number");
        return v.asDouble();
    }

    public Boolean bool(String f) {
        JsonNode v = node.get(f);
        if (v == null || v.isNull()) return null;
        if (!v.isBoolean()) throw ApiException.invalid(f, "type", "must be a boolean");
        return v.asBoolean();
    }

    public LocalDate date(String f) {
        String s = str(f);
        if (s == null) return null;
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (DateTimeParseException e) {
            throw ApiException.invalid(f, "format", "must be a date (YYYY-MM-DD)");
        }
    }

    public Instant instant(String f) {
        String s = str(f);
        return s == null ? null : parseInstant(f, s);
    }

    public static Instant parseInstant(String f, String s) {
        try {
            if (s.length() == 10) return LocalDate.parse(s).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
            return java.time.OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeParseException e) {
            try {
                return Instant.parse(s);
            } catch (DateTimeParseException e2) {
                throw ApiException.invalid(f, "format", "must be an ISO 8601 date-time");
            }
        }
    }

    public List<String> strList(String f) {
        JsonNode v = node.get(f);
        if (v == null || v.isNull()) return null;
        if (!v.isArray()) throw ApiException.invalid(f, "type", "must be an array of strings");
        List<String> out = new ArrayList<>();
        v.forEach(x -> {
            if (!x.isTextual()) throw ApiException.invalid(f, "type", "must be an array of strings");
            out.add(x.asText());
        });
        return out;
    }

    public List<Long> ids(String f, String prefix) {
        List<String> raw = strList(f);
        if (raw == null) return null;
        List<Long> out = new ArrayList<>();
        for (String s : raw) {
            Long id = Ids.tryDec(prefix, s);
            if (id == null) throw ApiException.invalid(f, "invalid_id", "contains an invalid " + Ids.label(prefix).toLowerCase() + " id: " + s);
            out.add(id);
        }
        return out;
    }

    public Long id(String f, String prefix) {
        String s = str(f);
        if (s == null) return null;
        Long id = Ids.tryDec(prefix, s);
        if (id == null) throw ApiException.invalid(f, "invalid_id", "is not a valid " + Ids.label(prefix).toLowerCase() + " id");
        return id;
    }

    public <E extends Enum<E>> E enumValue(String f, Class<E> type) {
        String s = str(f);
        if (s == null) return null;
        try {
            return Enum.valueOf(type, s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid(f, "enum", "must be one of " + java.util.Arrays.toString(type.getEnumConstants()));
        }
    }

    public String oneOf(String f, String... allowed) {
        String s = str(f);
        if (s == null) return null;
        String up = s.trim().toUpperCase();
        for (String a : allowed) if (a.equals(up)) return up;
        throw ApiException.invalid(f, "enum", "must be one of " + String.join(", ", allowed));
    }

    public Patch obj(String f) {
        JsonNode v = node.get(f);
        if (v == null || v.isNull()) return null;
        if (!v.isObject()) throw ApiException.invalid(f, "type", "must be an object");
        return new Patch(v);
    }

    public List<Patch> objList(String f) {
        JsonNode v = node.get(f);
        if (v == null || v.isNull()) return null;
        if (!v.isArray()) throw ApiException.invalid(f, "type", "must be an array of objects");
        List<Patch> out = new ArrayList<>();
        v.forEach(x -> out.add(new Patch(x)));
        return out;
    }

    public String json(String f) {
        JsonNode v = node.get(f);
        return v == null || v.isNull() ? null : v.toString();
    }

    public ObjectNode copy() { return node.deepCopy(); }
}
