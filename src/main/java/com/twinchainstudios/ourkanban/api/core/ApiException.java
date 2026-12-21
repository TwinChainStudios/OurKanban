package com.twinchainstudios.ourkanban.api.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An error that maps directly to an RFC 9457 problem response. */
public class ApiException extends RuntimeException {
    private final int status;
    private final String code;
    private final Map<String, Object> extra = new LinkedHashMap<>();

    public ApiException(int status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }

    public ApiException with(String key, Object value) {
        extra.put(key, value);
        return this;
    }

    public int status() { return status; }
    public String code() { return code; }
    public Map<String, Object> extra() { return extra; }

    public static ApiException notFound(String what) { return new ApiException(404, "not_found", what + " not found"); }
    public static ApiException forbidden(String detail) { return new ApiException(403, "forbidden", detail); }
    public static ApiException conflict(String detail) { return new ApiException(409, "conflict", detail); }
    public static ApiException badRequest(String detail) { return new ApiException(400, "bad_request", detail); }

    public static ApiException invalid(String field, String code, String message) {
        return new ApiException(422, "validation_failed", field + " " + message)
                .with("errors", List.of(Map.of("field", field, "code", code, "message", message)));
    }
}
