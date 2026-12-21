package com.twinchainstudios.ourkanban.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.Patch;
import com.twinchainstudios.ourkanban.model.domain.Project;
import org.springframework.stereotype.Service;

import java.util.*;

/** Project-defined task fields: text, number, date, select, user, url. */
@Service
public class CustomFields {

    public static final Set<String> TYPES = Set.of("text", "number", "date", "select", "user", "url");
    private final Views views;

    public CustomFields(Views views) {
        this.views = views;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> definitions(Project p) {
        Object raw = views.readJson(views.ext(p).customFields);
        return raw instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
    }

    /** Validates a full replacement of the definitions. */
    public List<Map<String, Object>> parseDefinitions(List<Patch> defs) {
        if (defs == null) throw ApiException.invalid("fields", "required", "must be an array");
        if (defs.size() > 50) throw ApiException.invalid("fields", "too_many", "can define at most 50 fields");
        Set<String> keys = new HashSet<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Patch d : defs) {
            String key = d.requireStr("key");
            if (!key.matches("[a-zA-Z][a-zA-Z0-9_]{0,39}")) throw ApiException.invalid("fields.key", "format", "must start with a letter and use letters, digits or _ (max 40)");
            if (!keys.add(key)) throw ApiException.invalid("fields.key", "duplicate", "is duplicated: " + key);
            String type = Optional.ofNullable(d.str("type")).orElse("").toLowerCase();
            if (!TYPES.contains(type)) throw ApiException.invalid("fields.type", "enum", "must be one of " + TYPES);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", key);
            m.put("name", Optional.ofNullable(d.str("name", 100)).orElse(key));
            m.put("type", type);
            m.put("required", Boolean.TRUE.equals(d.bool("required")));
            if (type.equals("select")) {
                List<String> options = d.strList("options");
                if (options == null || options.isEmpty()) throw ApiException.invalid("fields.options", "required", "select fields need options");
                m.put("options", options);
            }
            out.add(m);
        }
        return out;
    }

    public String validateValues(Project p, Patch values) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (values != null) apply(p, out, values);
        for (Map<String, Object> def : definitions(p)) {
            if (Boolean.TRUE.equals(def.get("required")) && !out.containsKey((String) def.get("key"))) {
                throw ApiException.invalid("customFields." + def.get("key"), "required", "is required");
            }
        }
        return out.isEmpty() ? null : views.writeJson(out);
    }

    @SuppressWarnings("unchecked")
    public String merge(Project p, String currentJson, Patch values, boolean clear) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!clear && views.readJson(currentJson) instanceof Map<?, ?> m) out.putAll((Map<String, Object>) m);
        if (values != null) apply(p, out, values);
        return out.isEmpty() ? null : views.writeJson(out);
    }

    private void apply(Project p, Map<String, Object> out, Patch values) {
        Map<String, Map<String, Object>> defs = new HashMap<>();
        for (Map<String, Object> d : definitions(p)) defs.put((String) d.get("key"), d);
        Iterator<String> it = values.raw().fieldNames();
        while (it.hasNext()) {
            String key = it.next();
            Map<String, Object> def = defs.get(key);
            String field = "customFields." + key;
            if (def == null) throw ApiException.invalid(field, "unknown", "is not a custom field of this project");
            JsonNode v = values.get(key);
            if (v.isNull()) {
                out.remove(key);
                continue;
            }
            switch ((String) def.get("type")) {
                case "number" -> { if (!v.isNumber()) throw ApiException.invalid(field, "type", "must be a number"); out.put(key, v.numberValue()); }
                case "date" -> out.put(key, values.date(key).toString());
                case "select" -> {
                    if (!v.isTextual() || !((List<?>) def.get("options")).contains(v.asText())) throw ApiException.invalid(field, "enum", "must be one of " + def.get("options"));
                    out.put(key, v.asText());
                }
                case "user" -> {
                    if (!v.isTextual() || Ids.tryDec(Ids.MEMBER, v.asText()) == null) throw ApiException.invalid(field, "type", "must be a member id");
                    out.put(key, v.asText());
                }
                case "url" -> {
                    if (!v.isTextual() || !v.asText().matches("(?i)https?://\\S+")) throw ApiException.invalid(field, "format", "must be an http(s) URL");
                    out.put(key, v.asText());
                }
                default -> {
                    if (!v.isTextual()) throw ApiException.invalid(field, "type", "must be a string");
                    if (v.asText().length() > 2000) throw ApiException.invalid(field, "too_long", "must be at most 2000 characters");
                    out.put(key, v.asText());
                }
            }
        }
    }
}
