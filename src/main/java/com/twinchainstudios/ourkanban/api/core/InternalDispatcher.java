package com.twinchainstudios.ourkanban.api.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs a /v1 operation in-process, on the current thread and transaction, with the
 * caller's identity. Used by POST /batch and the MCP server so they behave exactly like
 * the equivalent HTTP calls (same scopes, validation and errors).
 */
@Component
public class InternalDispatcher {

    public record Result(int status, Object body) {}

    private final RequestMappingHandlerMapping mapping;
    private final RequestMappingHandlerAdapter adapter;
    private final HandlerExceptionResolver resolver;
    private final ObjectMapper mapper;

    public InternalDispatcher(@Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapping,
                              RequestMappingHandlerAdapter adapter,
                              @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver,
                              ObjectMapper mapper) {
        this.mapping = mapping;
        this.adapter = adapter;
        this.resolver = resolver;
        this.mapper = mapper;
    }

    /** @param path path relative to /v1, may include a query string. */
    public Result dispatch(HttpServletRequest original, String method, String path, Object body) {
        if (path == null || !path.startsWith("/")) path = "/" + (path == null ? "" : path);
        String query = null;
        int q = path.indexOf('?');
        if (q >= 0) {
            query = path.substring(q + 1);
            path = path.substring(0, q);
        }
        byte[] bytes;
        try {
            bytes = body == null ? new byte[0] : mapper.writeValueAsBytes(body);
        } catch (Exception e) {
            return new Result(400, ApiProblemHandler.body(400, "bad_request", "Body is not valid JSON", null));
        }
        InternalRequest req = new InternalRequest(original, method.toUpperCase(), ApiPaths.PREFIX + path, query, bytes);
        CapturingResponse res = new CapturingResponse((HttpServletResponse) null);
        try {
            ServletRequestPathUtils.parseAndCache(req);
            HandlerExecutionChain chain = mapping.getHandler(req);
            if (chain == null) {
                return new Result(404, ApiProblemHandler.body(404, "not_found", "No such endpoint: " + method + " " + path, null));
            }
            Object handler = chain.getHandler();
            try {
                List<HandlerInterceptor> interceptors = chain.getInterceptorList();
                for (HandlerInterceptor i : interceptors) {
                    if (!i.preHandle(req, res, handler)) break;
                }
                adapter.handle(req, res, handler);
            } catch (Exception e) {
                if (resolver.resolveException(req, res, handler, e) == null) throw e;
            }
        } catch (Exception e) {
            return new Result(500, ApiProblemHandler.body(500, "internal_error", "Operation failed", null));
        }
        res.flushBuffer();
        Object parsed = null;
        byte[] out = res.bytes.toByteArray();
        if (out.length > 0) {
            try {
                parsed = mapper.readValue(out, Object.class);
            } catch (Exception e) {
                parsed = new String(out, StandardCharsets.UTF_8);
            }
        }
        return new Result(res.status, parsed);
    }

    static final class InternalRequest extends HttpServletRequestWrapper {
        private final String method, uri, query;
        private final byte[] body;
        private final Map<String, Object> attributes = new HashMap<>();
        private final Map<String, String[]> params = new LinkedHashMap<>();

        InternalRequest(HttpServletRequest original, String method, String uri, String query, byte[] body) {
            super(original);
            this.method = method;
            this.uri = uri;
            this.query = query;
            this.body = body;
            if (query != null) {
                for (String pair : query.split("&")) {
                    if (pair.isEmpty()) continue;
                    int eq = pair.indexOf('=');
                    String k = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
                    String v = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                    params.merge(k, new String[] {v}, (a, b) -> {
                        String[] c = new String[a.length + 1];
                        System.arraycopy(a, 0, c, 0, a.length);
                        c[a.length] = b[0];
                        return c;
                    });
                }
            }
        }

        @Override public String getMethod() { return method; }
        @Override public String getRequestURI() { return getContextPath() + uri; }
        @Override public StringBuffer getRequestURL() { return new StringBuffer(uri); }
        @Override public String getServletPath() { return uri; }
        @Override public String getPathInfo() { return null; }
        @Override public String getQueryString() { return query; }
        @Override public String getContentType() { return body.length > 0 ? "application/json" : null; }
        @Override public int getContentLength() { return body.length; }
        @Override public long getContentLengthLong() { return body.length; }
        @Override public String getCharacterEncoding() { return "UTF-8"; }
        @Override public jakarta.servlet.DispatcherType getDispatcherType() { return jakarta.servlet.DispatcherType.REQUEST; }

        @Override
        public String getHeader(String name) {
            if (name.equalsIgnoreCase("Content-Type")) return getContentType();
            if (name.equalsIgnoreCase("Accept")) return "application/json";
            if (name.equalsIgnoreCase("If-Match") || name.equalsIgnoreCase("Idempotency-Key")) return null;
            return super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            String v = getHeader(name);
            return v == null ? Collections.emptyEnumeration() : Collections.enumeration(List.of(v));
        }

        @Override public String getParameter(String name) { String[] v = params.get(name); return v == null ? null : v[0]; }
        @Override public Map<String, String[]> getParameterMap() { return params; }
        @Override public Enumeration<String> getParameterNames() { return Collections.enumeration(params.keySet()); }
        @Override public String[] getParameterValues(String name) { return params.get(name); }
        @Override public Object getAttribute(String name) { return attributes.get(name); }
        @Override public Enumeration<String> getAttributeNames() { return Collections.enumeration(attributes.keySet()); }
        @Override public void setAttribute(String name, Object o) { attributes.put(name, o); }
        @Override public void removeAttribute(String name) { attributes.remove(name); }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                public boolean isFinished() { return in.available() == 0; }
                public boolean isReady() { return true; }
                public void setReadListener(ReadListener l) { }
                public int read() { return in.read(); }
            };
        }

        @Override
        public java.io.BufferedReader getReader() {
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }

    static final class CapturingResponse extends HttpServletResponseWrapper {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int status = 200;
        String contentType;
        final Map<String, String> headers = new HashMap<>();
        private PrintWriter writer;

        CapturingResponse(HttpServletResponse ignored) {
            super(new NoopResponse());
        }

        @Override public void setStatus(int sc) { status = sc; }
        @Override public int getStatus() { return status; }
        @Override public void sendError(int sc) { status = sc; }
        @Override public void sendError(int sc, String msg) { status = sc; }
        @Override public void setContentType(String type) { contentType = type; }
        @Override public String getContentType() { return contentType; }
        @Override public void setHeader(String n, String v) { headers.put(n, v); }
        @Override public void addHeader(String n, String v) { headers.put(n, v); }
        @Override public String getHeader(String n) { return headers.get(n); }
        @Override public java.util.Collection<String> getHeaders(String n) { String v = headers.get(n); return v == null ? List.of() : List.of(v); }
        @Override public java.util.Collection<String> getHeaderNames() { return headers.keySet(); }
        @Override public boolean containsHeader(String n) { return headers.containsKey(n); }
        @Override public boolean isCommitted() { return false; }
        @Override public void reset() { bytes.reset(); }
        @Override public void resetBuffer() { bytes.reset(); }
        @Override public void setCharacterEncoding(String c) { }
        @Override public String getCharacterEncoding() { return "UTF-8"; }

        @Override
        public ServletOutputStream getOutputStream() {
            return new ServletOutputStream() {
                public boolean isReady() { return true; }
                public void setWriteListener(WriteListener l) { }
                public void write(int b) { bytes.write(b); }
            };
        }

        @Override
        public PrintWriter getWriter() {
            if (writer == null) writer = new PrintWriter(new java.io.OutputStreamWriter(bytes, StandardCharsets.UTF_8), true);
            return writer;
        }

        @Override
        public void flushBuffer() {
            if (writer != null) writer.flush();
        }
    }

    /** A do-nothing response so the wrapper never touches the real one. */
    static final class NoopResponse extends HttpServletResponseWrapper {
        NoopResponse() {
            super((HttpServletResponse) java.lang.reflect.Proxy.newProxyInstance(
                    NoopResponse.class.getClassLoader(), new Class<?>[] {HttpServletResponse.class},
                    (proxy, m, args) -> {
                        Class<?> r = m.getReturnType();
                        if (r == boolean.class) return false;
                        if (r == int.class) return 0;
                        if (r == long.class) return 0L;
                        return null;
                    }));
        }
    }
}
