package com.twinchainstudios.ourkanban.api.core;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.lang.NonNull;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Applies the generic response features of /v1: the sparse fieldset ({@code ?fields=})
 * and the ETag header for objects that carry a {@code version}.
 */
@RestControllerAdvice(basePackages = "com.twinchainstudios.ourkanban.api.web")
public class ApiResponseAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(@NonNull MethodParameter returnType, @NonNull Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object beforeBodyWrite(Object body, @NonNull MethodParameter returnType, @NonNull MediaType contentType,
                                  @NonNull Class<? extends HttpMessageConverter<?>> converterType,
                                  @NonNull ServerHttpRequest request, @NonNull ServerHttpResponse response) {
        if (!(body instanceof Map<?, ?> map) || map.containsKey("code") && map.containsKey("status") && map.containsKey("title")) {
            return body;
        }
        Object version = map.get("version");
        if (version != null && !map.containsKey("data")) {
            response.getHeaders().setETag("\"" + version + "\"");
        }
        if (request instanceof ServletServerHttpRequest sr) {
            String fields = sr.getServletRequest().getParameter("fields");
            if (fields != null && !fields.isBlank()) {
                Set<String> keep = J.csvSet(fields);
                if (map.containsKey("data") && map.get("data") instanceof List<?> list) {
                    Map<String, Object> out = new LinkedHashMap<>((Map<String, Object>) map);
                    out.put("data", list.stream().map(o -> o instanceof Map<?, ?> m ? pick((Map<String, Object>) m, keep) : o).toList());
                    return out;
                }
                return pick((Map<String, Object>) map, keep);
            }
        }
        return body;
    }

    private static Map<String, Object> pick(Map<String, Object> m, Set<String> keep) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (m.containsKey("id")) out.put("id", m.get("id"));
        for (String k : keep) {
            if (m.containsKey(k)) out.put(k, m.get(k));
        }
        return out;
    }
}
