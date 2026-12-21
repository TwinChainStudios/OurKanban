package com.twinchainstudios.ourkanban.api.core;

import com.twinchainstudios.ourkanban.exception.AlreadyExistsException;
import com.twinchainstudios.ourkanban.exception.AuthenticationException;
import com.twinchainstudios.ourkanban.exception.ConflictException;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.exception.InvalidTokenException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Turns every error raised by a /v1 controller into RFC 9457 problem details. */
@RestControllerAdvice(basePackages = "com.twinchainstudios.ourkanban.api")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiProblemHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiProblemHandler.class);
    public static final MediaType PROBLEM = MediaType.parseMediaType("application/problem+json");

    public static String title(int status) {
        return switch (status) {
            case 400 -> "Bad request";
            case 401 -> "Unauthenticated";
            case 403 -> "Forbidden";
            case 404 -> "Not found";
            case 405 -> "Method not allowed";
            case 409 -> "Conflict";
            case 412 -> "Version mismatch";
            case 413 -> "Payload too large";
            case 415 -> "Unsupported media type";
            case 422 -> "Validation failed";
            case 429 -> "Rate limited";
            case 503 -> "Unavailable";
            default -> status >= 500 ? "Internal error" : "Error";
        };
    }

    public static Map<String, Object> body(int status, String code, String detail, Map<String, Object> extra) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("type", "/docs/api#errors");
        b.put("title", title(status));
        b.put("status", status);
        b.put("code", code);
        b.put("detail", detail);
        if (extra != null) b.putAll(extra);
        ApiContext ctx = ApiContext.peek();
        if (ctx != null) b.put("requestId", ctx.requestId);
        return b;
    }

    private static ResponseEntity<Object> respond(int status, String code, String detail, Map<String, Object> extra) {
        return ResponseEntity.status(status).contentType(PROBLEM).body(body(status, code, detail, extra));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Object> api(ApiException e) {
        return respond(e.status(), e.code(), e.getMessage(), e.extra());
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<Object> notFound(NotFoundException e) { return respond(404, "not_found", e.getMessage(), null); }

    @ExceptionHandler(ForbiddenOperationException.class)
    public ResponseEntity<Object> forbidden(ForbiddenOperationException e) { return respond(403, "forbidden", e.getMessage(), null); }

    @ExceptionHandler({ConflictException.class, AlreadyExistsException.class})
    public ResponseEntity<Object> conflict(RuntimeException e) { return respond(409, "conflict", e.getMessage(), null); }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Object> auth(AuthenticationException e) { return respond(401, "unauthenticated", e.getMessage(), null); }

    @ExceptionHandler({InvalidTokenException.class, IllegalArgumentException.class})
    public ResponseEntity<Object> invalid(RuntimeException e) { return respond(422, "validation_failed", e.getMessage(), null); }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Object> validation(MethodArgumentNotValidException e) {
        List<Map<String, String>> errors = e.getBindingResult().getFieldErrors().stream()
                .map(f -> Map.of("field", f.getField(), "code", String.valueOf(f.getCode()), "message", String.valueOf(f.getDefaultMessage())))
                .toList();
        return respond(422, "validation_failed", "The request body is invalid", Map.of("errors", errors));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class, MissingServletRequestPartException.class})
    public ResponseEntity<Object> bad(Exception e) {
        String detail = e instanceof HttpMessageNotReadableException ? "Malformed JSON body" : e.getMessage();
        return respond(400, "bad_request", detail, null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Object> method(HttpRequestMethodNotSupportedException e) {
        return respond(405, "method_not_allowed", e.getMessage(), null);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Object> media(HttpMediaTypeNotSupportedException e) {
        return respond(415, "unsupported_media_type", e.getMessage(), null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Object> tooLarge(MaxUploadSizeExceededException e) {
        return respond(413, "payload_too_large", "The upload is too large", null);
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Object> optimistic(ObjectOptimisticLockingFailureException e) {
        return respond(412, "version_mismatch", "Someone else changed this object; fetch it again and retry", null);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> integrity(DataIntegrityViolationException e) {
        return respond(409, "conflict", "The change conflicts with existing data (duplicate name or object in use)", null);
    }

    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<Object> noRoute(Exception e) { return respond(404, "not_found", "No such endpoint", null); }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> other(Exception e) {
        log.error("Unhandled API error", e);
        return respond(500, "internal_error", "Something went wrong on our side", null);
    }
}
