package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.ProjectTheme;
import com.twinchainstudios.ourkanban.api.model.StoredFile;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.Project;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Themes that change how the web app looks inside a project. The format is in the "Themes" guide of docs/api/reference.md. */
@RestController
@RequestMapping("/v1/projects/{projectId}")
@Transactional
public class ThemesController {

    private final Access access;
    private final ThemeOps themes;
    private final FileStore fileStore;

    public ThemesController(Access access, ThemeOps themes, FileStore fileStore) {
        this.access = access;
        this.themes = themes;
        this.fileStore = fileStore;
    }

    @GetMapping("/themes")
    @RequireScope("projects:read")
    public Map<String, Object> list(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        return ListQuery.of(req).page(themes.list(p), Map.of("createdAt", ListQuery.by((ProjectTheme t) -> t.id),
                "name", ListQuery.by((ProjectTheme t) -> t.name.toLowerCase())), t -> themes.view(p, t));
    }

    @PostMapping(value = "/themes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireScope("projects:write")
    public ResponseEntity<Object> upload(@PathVariable String projectId, @RequestParam("file") MultipartFile file,
                                         @RequestParam(required = false) String name, @RequestParam(required = false) String description,
                                         @RequestParam(defaultValue = "true") boolean activate) throws IOException {
        Project p = access.writable(projectId, "THEME_MANAGE");
        if (file.getSize() > ThemePackage.MAX_BYTES) throw new ApiException(413, "payload_too_large", "Themes can have at most 10 MB");
        ThemePackage content = ThemePackage.read(file.getBytes(), file.getOriginalFilename());
        String fallback = content.name != null || file.getOriginalFilename() == null ? null
                : file.getOriginalFilename().replaceFirst("\\.[^.]*$", "");
        return created(p, content, name == null || name.isBlank() ? fallback : name, description, activate);
    }

    /** The same without multipart, for scripts and agents that write the theme themselves. */
    @PostMapping(value = "/themes", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireScope("projects:write")
    public ResponseEntity<Object> create(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "THEME_MANAGE");
        Patch b = new Patch(body);
        ThemePackage content;
        if (b.str("fileId") != null) {
            StoredFile f = access.file(b.str("fileId"));
            if (f.size > ThemePackage.MAX_BYTES) throw new ApiException(413, "payload_too_large", "Themes can have at most 10 MB");
            content = ThemePackage.read(fileStore.read(f), f.name);
        } else {
            List<Patch> files = b.has("files") ? b.objList("files") : null;
            if (files == null || files.isEmpty()) throw ApiException.invalid("files", "required", "or fileId is required");
            Map<String, byte[]> contents = new LinkedHashMap<>();
            for (Patch f : files) {
                String path = f.requireStr("path");
                String text = f.str("content");
                if (text == null) throw ApiException.invalid("files", "required", "need content in " + path);
                byte[] data;
                try {
                    data = "BASE64".equals(f.oneOf("encoding", "UTF8", "BASE64")) ? Base64.getDecoder().decode(text) : text.getBytes(StandardCharsets.UTF_8);
                } catch (IllegalArgumentException e) {
                    throw ApiException.invalid("files", "base64", "have invalid Base64 in " + path);
                }
                if (contents.put(path, data) != null) throw ApiException.invalid("files", "duplicate", "have the same path twice: " + path);
            }
            content = ThemePackage.of(contents);
        }
        return created(p, content, b.str("name"), b.str("description"), !Boolean.FALSE.equals(b.bool("activate")));
    }

    private ResponseEntity<Object> created(Project p, ThemePackage content, String name, String description, boolean activate) {
        ProjectTheme t = themes.create(p, content, name(name), description(description));
        if (activate) themes.activate(p, t);
        return ResponseEntity.status(201).body(details(p, t, content));
    }

    private static String name(String name) {
        if (name == null || name.isBlank()) return null;
        if (name.trim().length() > 100) throw ApiException.invalid("name", "too_long", "must be at most 100 characters");
        return name.trim();
    }

    private static String description(String description) {
        if (description == null || description.isBlank()) return null;
        if (description.length() > 1000) throw ApiException.invalid("description", "too_long", "must be at most 1000 characters");
        return description;
    }

    private Map<String, Object> details(Project p, ProjectTheme t, ThemePackage content) {
        Map<String, Object> m = themes.view(p, t);
        m.putAll(parts(content));
        m.put("downloadUrl", "/api/v1/projects/" + Ids.enc(Ids.PROJECT, p.getId()) + "/themes/" + Ids.enc(Ids.THEME, t.id) + "/download?"
                + fileStore.signature("theme:" + t.id));
        m.put("files", content.files.entrySet().stream()
                .map(e -> J.obj("path", e.getKey(), "mimeType", ThemePackage.mimeType(e.getKey()), "size", e.getValue().length)).toList());
        return m;
    }

    private static Map<String, Object> parts(ThemePackage content) {
        return J.obj("mode", content.mode, "styles", content.styles, "background", content.background,
                "overlay", content.overlay, "preview", content.preview);
    }

    @GetMapping("/themes/{themeId}")
    @RequireScope("projects:read")
    public Map<String, Object> get(@PathVariable String projectId, @PathVariable String themeId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ProjectTheme t = themes.find(p, themeId);
        return details(p, t, themes.read(t));
    }

    @PatchMapping("/themes/{themeId}")
    @RequireScope("projects:write")
    public Map<String, Object> update(@PathVariable String projectId, @PathVariable String themeId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "THEME_MANAGE");
        ProjectTheme t = themes.find(p, themeId);
        Patch b = new Patch(body);
        themes.rename(p, t, b.has("name") ? name(b.requireStr("name")) : t.name,
                b.has("description") ? description(b.str("description")) : t.description);
        return themes.view(p, t);
    }

    @DeleteMapping("/themes/{themeId}")
    @RequireScope("projects:write")
    public ResponseEntity<Void> delete(@PathVariable String projectId, @PathVariable String themeId) {
        Project p = access.writable(projectId, "THEME_MANAGE");
        ProjectTheme t = themes.find(p, themeId);
        boolean own = access.member(p).getId().equals(t.uploadedByMemberId);
        if (!own && !access.has(p, "PROJECT_EDIT")) throw ApiException.forbidden("Only who uploaded it, the leader or project editors can delete this theme");
        themes.delete(p, t);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/themes/{themeId}/file")
    @RequireScope("projects:read")
    public Map<String, Object> file(@PathVariable String projectId, @PathVariable String themeId, @RequestParam String path) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        byte[] data = themes.read(themes.find(p, themeId)).files.get(path);
        if (data == null) throw ApiException.notFound("File");
        boolean text = ThemePackage.isText(path);
        return J.obj("path", path, "mimeType", ThemePackage.mimeType(path), "encoding", text ? "UTF8" : "BASE64",
                "content", text ? new String(data, StandardCharsets.UTF_8) : Base64.getEncoder().encodeToString(data));
    }

    /** Everything the web app needs to show a theme, in one answer. */
    @GetMapping("/themes/{themeId}/content")
    @RequireScope("projects:read")
    public ResponseEntity<Object> content(@PathVariable String projectId, @PathVariable String themeId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ProjectTheme t = themes.find(p, themeId);
        // The package never changes. The number is for changes in how it is prepared.
        String etag = "\"" + t.sha256 + "-1\"";
        HttpHeaders headers = new HttpHeaders();
        headers.setETag(etag);
        headers.setCacheControl("private, no-cache");
        if (etag.equals(req.getHeader("If-None-Match"))) return ResponseEntity.status(304).headers(headers).build();
        ThemePackage content = themes.read(t);
        Map<String, Object> m = J.obj("id", themeId, "name", t.name);
        m.putAll(parts(content));
        m.put("css", content.compiledCss());
        m.put("files", content.files.entrySet().stream().map(e -> J.obj("path", e.getKey(), "mimeType", ThemePackage.mimeType(e.getKey()),
                "data", Base64.getEncoder().encodeToString(e.getValue()))).toList());
        return ResponseEntity.ok().headers(headers).body(m);
    }

    @GetMapping("/themes/{themeId}/download")
    @RequireScope("public")
    public ResponseEntity<byte[]> download(@PathVariable String projectId, @PathVariable String themeId,
                                           @RequestParam(required = false) String expires, @RequestParam(required = false) String token) {
        ProjectTheme t;
        if (token != null) {
            t = themes.findSigned(projectId, themeId, expires, token);
        } else {
            ApiContext.require().requireScope("projects:read");
            t = themes.find(access.project(projectId, "PROJECT_VIEW"), themeId);
        }
        String fileName = t.name.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_") + ".zip";
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(themes.zip(t));
    }

    // ---------- the active theme ----------

    private Map<String, Object> active(Project p) {
        ProjectTheme t = themes.active(p);
        return J.obj("activeThemeId", t == null ? null : Ids.enc(Ids.THEME, t.id), "theme", t == null ? null : themes.view(p, t));
    }

    @GetMapping("/theme")
    @RequireScope("projects:read")
    public Map<String, Object> getActive(@PathVariable String projectId) {
        return active(access.project(projectId, "PROJECT_VIEW"));
    }

    @PutMapping("/theme")
    @RequireScope("projects:write")
    public Map<String, Object> setActive(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "THEME_MANAGE");
        Patch b = new Patch(body);
        if (!b.has("themeId")) throw ApiException.invalid("themeId", "required", "is required (null for the normal look)");
        String id = b.str("themeId");
        themes.activate(p, id == null ? null : themes.find(p, id));
        return active(p);
    }
}
