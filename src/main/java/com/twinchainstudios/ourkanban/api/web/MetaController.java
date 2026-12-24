package com.twinchainstudios.ourkanban.api.web;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.service.ActivityService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/v1")
public class MetaController {

    public static final String VERSION = "1.6.0";
    private final ApiRequestFilter rateLimits;

    public MetaController(ApiRequestFilter rateLimits) {
        this.rateLimits = rateLimits;
    }

    @GetMapping({"", "/"})
    @RequireScope("public")
    public Map<String, Object> info() {
        return J.obj("name", "OurKanban API", "version", VERSION,
                "openapi", "/api/v1/openapi.json", "mcp", "/api/v1/mcp", "docs", "/docs/api",
                "capabilities", List.of("api-keys", "oauth", "idempotency", "dry-run", "optimistic-locking", "batch", "webhooks", "sse", "mcp", "jobs"));
    }

    @GetMapping(value = "/openapi.json", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequireScope("public")
    public ResponseEntity<String> openapi() throws IOException {
        ClassPathResource r = new ClassPathResource("api/openapi.json");
        if (!r.exists()) throw ApiException.notFound("OpenAPI document");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .body(StreamUtils.copyToString(r.getInputStream(), StandardCharsets.UTF_8));
    }

    @GetMapping("/health")
    @RequireScope("public")
    public Map<String, Object> health() {
        return J.obj("status", "ok", "version", VERSION);
    }

    @GetMapping("/changelog")
    @RequireScope("public")
    public Map<String, Object> changelog() {
        return J.obj("data", List.of(
                J.obj("version", "1.6.0", "date", "2026-12-24", "changes", List.of(
                        "MCP clients can send files: POST /files/uploads (createUpload) returns a one-time address to PUT the file to.",
                        "POST /files also takes small files as Base64 in `content`, and is available as an MCP tool.",
                        "The MCP tools that edit things list their fields. Before, they had none and changed nothing.",
                        "MCP tools refuse arguments they don't know instead of ignoring them.",
                        "Reading a theme gives a `downloadUrl` for its .zip.",
                        "Arranging the personal space needs `projects:write` instead of `profile:write`, so connected apps can do it.",
                        "PUT /me/avatar also takes the `fileId` of an uploaded image."),
                        "deprecations", List.of()),
                J.obj("version", "1.5.0", "date", "2026-12-24", "changes", List.of(
                        "Exports carry the whole project, with images, PDFs, attachments and themes. They are private to whoever made them and deleted after a day.",
                        "Imports keep authors, assignees and dates. People without an account here become members with `placeholder: true` and `user: null`, unless `people` says who they are.",
                        "The leader can give such a temporary name to a member: /projects/{projectId}/members/{memberId}/assign.",
                        "Big files to import are uploaded with /files/import.",
                        "Duplicated projects include their files, and keep the people when `include` has `members`.",
                        "The personal space can be read and arranged: /me/personal-space."),
                        "deprecations", List.of()),
                J.obj("version", "1.4.0", "date", "2026-12-24", "changes", List.of(
                        "Projects can have themes that change how the web app looks for everyone in them: /projects/{projectId}/themes and /projects/{projectId}/theme.",
                        "Projects have `activeThemeId`, and there is a new THEME_MANAGE permission."),
                        "deprecations", List.of()),
                J.obj("version", "1.3.0", "date", "2026-12-24", "changes", List.of(
                        "Projects can have task drawers, for example one per sprint: /projects/{projectId}/drawers.",
                        "Tasks have a `drawerId`, which can be set when creating or updating them and used to filter lists.",
                        "Snapshots and project exports include `drawers`."),
                        "deprecations", List.of()),
                J.obj("version", "1.2.0", "date", "2026-12-23", "changes", List.of(
                        "Third-party apps can connect with OAuth 2.1 (authorization code + PKCE), for example Claude through the MCP server."),
                        "deprecations", List.of()),
                J.obj("version", "1.1.0", "date", "2026-12-22", "changes", List.of(
                        "Projects can have several blackboards: /projects/{projectId}/blackboards. /blackboard is the main one.",
                        "A blackboard can be placed on another as a BLACKBOARD_REFERENCE element.",
                        "Project exports contain a `blackboards` list instead of `blackboard`; both can be imported."),
                        "deprecations", List.of()),
                J.obj("version", "1.0.0", "date", "2026-12-20",
                "changes", List.of("First public version of the OurKanban API."), "deprecations", List.of())));
    }

    @GetMapping("/auth/whoami")
    @RequireScope("any")
    public Map<String, Object> whoami() {
        ApiContext c = ApiContext.require();
        return J.obj(
                "userId", Ids.enc(Ids.USER, c.userId),
                "username", c.username,
                "tokenType", c.tokenType.name(),
                "apiKeyId", Ids.enc(Ids.KEY, c.apiKeyId),
                "appId", Ids.enc(Ids.GRANT, c.grantId),
                "scopes", c.isScoped() ? c.scopes.stream().sorted().toList() : List.of("*"),
                "projectIds", c.keyProjectIds == null ? null : c.keyProjectIds.stream().sorted().map(id -> Ids.enc(Ids.PROJECT, id)).toList(),
                "workGroupIds", c.keyWorkGroupIds == null ? null : c.keyWorkGroupIds.stream().sorted().map(id -> Ids.enc(Ids.WORKGROUP, id)).toList(),
                "rateLimit", rateLimits.status(c.rateBucket()));
    }

    @GetMapping("/webhooks/event-types")
    @RequireScope("public")
    public Map<String, Object> eventTypes() {
        return ListQuery.all(ActivityService.EVENT_TYPES);
    }

    /** Unknown /v1 routes answer with problem details instead of the generic error page. */
    @RequestMapping("/**")
    @RequireScope("public")
    public ResponseEntity<Object> unknown(HttpServletRequest request) {
        throw new ApiException(404, "not_found", "No such endpoint: " + request.getMethod() + " " + ApiPaths.path(request));
    }
}
