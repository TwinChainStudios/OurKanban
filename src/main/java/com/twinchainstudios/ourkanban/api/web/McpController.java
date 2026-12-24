package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.twinchainstudios.ourkanban.api.core.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Model Context Protocol server (Streamable HTTP transport, JSON responses). Every public
 * operation of the OpenAPI spec is exposed as a tool named by its operationId; calls run
 * in-process with the caller's token, scopes and audit trail (source MCP).
 */
@RestController
@RequestMapping("/v1/mcp")
public class McpController {

    static final String PROTOCOL = "2025-06-18";
    /** What makes no sense as a tool: other protocols, binary bodies and answers. Each has a tool that does the same. */
    static final Set<String> HIDDEN = Set.of("mcpEndpoint", "callMcp", "mcp", "batch", "streamEvents", "getOpenApi", "getIcsFeed", "downloadFile", "uploadToLink", "uploadImportFile",
            "getThemeContent", "downloadTheme");

    private final ObjectMapper mapper;
    private final InternalDispatcher dispatcher;
    private final OAuthUrls urls;
    private volatile List<Tool> tools;

    record Param(String name, String in, boolean required) {}
    record Tool(String name, String method, String path, String description, List<Param> params, boolean hasBody, ObjectNode inputSchema, String scope) {}

    public McpController(ObjectMapper mapper, InternalDispatcher dispatcher, OAuthUrls urls) {
        this.urls = urls;
        this.mapper = mapper;
        this.dispatcher = dispatcher;
    }

    private List<Tool> tools() {
        if (tools != null) return tools;
        try (InputStream specIn = new ClassPathResource("api/openapi.json").getInputStream()) {
            JsonNode spec = mapper.readTree(specIn);
            List<Tool> out = new ArrayList<>();
            spec.get("paths").fields().forEachRemaining(pe -> pe.getValue().fields().forEachRemaining(me -> {
                String method = me.getKey().toUpperCase();
                if (!Set.of("GET", "POST", "PUT", "PATCH", "DELETE").contains(method)) return;
                JsonNode op = me.getValue();
                String name = op.path("operationId").asText(null);
                if (name == null || HIDDEN.contains(name)) return;
                ObjectNode schema = mapper.createObjectNode().put("type", "object");
                ObjectNode props = schema.putObject("properties");
                ArrayNode required = mapper.createArrayNode();
                List<Param> params = new ArrayList<>();
                for (JsonNode p : op.path("parameters")) {
                    String in = p.path("in").asText();
                    if (in.equals("header")) continue;
                    String pn = p.path("name").asText();
                    ObjectNode s = p.has("schema") ? p.get("schema").deepCopy() : mapper.createObjectNode().put("type", "string");
                    if (p.hasNonNull("description") && !p.get("description").asText().isBlank()) s.put("description", p.get("description").asText());
                    props.set(pn, s);
                    boolean req = p.path("required").asBoolean(false);
                    if (req) required.add(pn);
                    params.add(new Param(pn, in, req));
                }
                JsonNode body = op.path("requestBody").path("content").path("application/json").path("schema");
                boolean hasBody = !body.isMissingNode();
                if (hasBody) {
                    body.path("properties").fields().forEachRemaining(bp -> {
                        if (!props.has(bp.getKey())) props.set(bp.getKey(), bp.getValue().deepCopy());
                    });
                    for (JsonNode r : body.path("required")) required.add(r.asText());
                }
                if (!required.isEmpty()) schema.set("required", required);
                String scope = op.path("security").path(0).path("bearer").path(0).asText("any");
                String desc = op.path("summary").asText("") + (op.hasNonNull("description") ? "\n\n" + op.get("description").asText() : "")
                        + "\n\n" + method + " " + pe.getKey() + " (scope: " + scope + ")";
                out.add(new Tool(name, method, pe.getKey(), desc.trim(), params, hasBody, schema, scope));
            }));
            tools = out;
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Could not read the OpenAPI spec", e);
        }
    }

    @PostMapping
    @RequireScope("any")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ResponseEntity<Object> handle(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        ApiContext ctx = ApiContext.require();
        ctx.source = "MCP";
        if (body == null) return ResponseEntity.badRequest().body(error(null, -32700, "Parse error"));
        if (body.isArray()) {
            List<Object> out = new ArrayList<>();
            for (JsonNode m : body) {
                Object r = message(m, req);
                if (r != null) out.add(r);
            }
            return out.isEmpty() ? ResponseEntity.accepted().build() : ResponseEntity.ok(out);
        }
        Object r = message(body, req);
        return r == null ? ResponseEntity.accepted().build() : ResponseEntity.ok().header("Mcp-Session-Id", "stateless").body(r);
    }

    @GetMapping
    @RequireScope("any")
    public ResponseEntity<Object> get() {
        // No server-initiated stream: clients use POST only (allowed by the transport spec).
        return ResponseEntity.status(405).header("Allow", "POST").build();
    }

    private Object message(JsonNode m, HttpServletRequest req) {
        JsonNode id = m.get("id");
        String method = m.path("method").asText(null);
        if (method == null) return id == null ? null : error(id, -32600, "Invalid request");
        if (id == null || id.isNull()) return null; // notification (e.g. notifications/initialized)
        try {
            return switch (method) {
                case "initialize" -> ok(id, J.obj(
                        "protocolVersion", m.path("params").path("protocolVersion").asText(PROTOCOL).compareTo(PROTOCOL) < 0
                                ? m.path("params").path("protocolVersion").asText() : PROTOCOL,
                        "capabilities", J.obj("tools", J.obj("listChanged", false)),
                        "serverInfo", J.obj("name", "ourkanban", "title", "OurKanban", "version", MetaController.VERSION),
                        "instructions", "Tools mirror the OurKanban REST API (/api/v1). Start with getProjectSnapshot to orient. "
                                + "IDs are prefixed strings (prj_, tsk_, col_, mem_). Destructive tools accept dryRun=true. "
                                + "To send a file (theme .zip, attachment, image, PDF, project to import), call createUpload, PUT the bytes to the uploadUrl it returns "
                                + "and pass the id of the file you get back as fileId. Addresses that start with / are on " + urls.base(req) + "."));
                case "ping" -> ok(id, Map.of());
                case "tools/list" -> ok(id, J.obj("tools", visibleTools().stream().map(t -> J.obj(
                        "name", t.name(), "description", t.description(), "inputSchema", t.inputSchema(),
                        "annotations", J.obj("readOnlyHint", t.method().equals("GET"), "destructiveHint", t.method().equals("DELETE")))).toList()));
                case "tools/call" -> ok(id, call(m.path("params"), req));
                default -> error(id, -32601, "Method not found: " + method);
            };
        } catch (ApiException e) {
            return error(id, -32602, e.getMessage());
        }
    }

    /** Tools the token's scopes allow, so agents don't see what they can't use. */
    private List<Tool> visibleTools() {
        ApiContext c = ApiContext.require();
        if (!c.isScoped()) return tools();
        Set<String> expanded = Scopes.expand(c.scopes);
        return tools().stream().filter(t -> Scopes.satisfies(expanded, t.scope())).toList();
    }

    private Map<String, Object> call(JsonNode params, HttpServletRequest req) {
        String name = params.path("name").asText();
        Tool t = tools().stream().filter(x -> x.name().equals(name)).findFirst()
                .orElseThrow(() -> ApiException.badRequest("Unknown tool: " + name));
        JsonNode args = params.path("arguments");
        // Ignoring them would look like the change was made.
        List<String> unknown = new ArrayList<>();
        args.fieldNames().forEachRemaining(a -> { if (!t.inputSchema().path("properties").has(a)) unknown.add(a); });
        if (!unknown.isEmpty()) {
            List<String> known = new ArrayList<>();
            t.inputSchema().path("properties").fieldNames().forEachRemaining(known::add);
            return toolError("Unknown arguments: " + String.join(", ", unknown) + ". " + name + " takes: " + String.join(", ", known));
        }
        String path = t.path();
        StringBuilder query = new StringBuilder();
        Set<String> consumed = new HashSet<>();
        for (Param p : t.params()) {
            JsonNode v = args.get(p.name());
            if (v == null || v.isNull()) {
                if (p.required()) return toolError("Missing required argument `" + p.name() + "`");
                continue;
            }
            consumed.add(p.name());
            String s = v.isTextual() ? v.asText() : v.toString();
            if (p.in().equals("path")) path = path.replace("{" + p.name() + "}", URLEncoder.encode(s, StandardCharsets.UTF_8));
            else if (p.in().equals("query")) query.append(query.isEmpty() ? "?" : "&").append(p.name()).append('=').append(URLEncoder.encode(s, StandardCharsets.UTF_8));
        }
        Object body = null;
        if (t.hasBody() && args.isObject()) {
            ObjectNode b = mapper.createObjectNode();
            args.fields().forEachRemaining(f -> { if (!consumed.contains(f.getKey())) b.set(f.getKey(), f.getValue()); });
            body = b;
        }
        InternalDispatcher.Result r = dispatcher.dispatch(req, t.method(), path + query, body);
        String text;
        try {
            text = r.body() == null ? "{\"status\":" + r.status() + "}" : mapper.writeValueAsString(r.body());
        } catch (Exception e) {
            text = String.valueOf(r.body());
        }
        Map<String, Object> out = J.obj("content", List.of(J.obj("type", "text", "text", text)), "isError", r.status() >= 400);
        if (r.body() instanceof Map<?, ?> m) out.put("structuredContent", m);
        return out;
    }

    private static Map<String, Object> toolError(String message) {
        return J.obj("content", List.of(J.obj("type", "text", "text", message)), "isError", true);
    }

    private static Map<String, Object> ok(JsonNode id, Object result) {
        return J.obj("jsonrpc", "2.0", "id", id, "result", result);
    }

    private static Map<String, Object> error(JsonNode id, int code, String message) {
        return J.obj("jsonrpc", "2.0", "id", id, "error", J.obj("code", code, "message", message));
    }
}
