package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.StoredFile;
import com.twinchainstudios.ourkanban.api.model.TaskAttachment;
import com.twinchainstudios.ourkanban.api.model.UploadLink;
import com.twinchainstudios.ourkanban.api.repo.AttachmentRepo;
import com.twinchainstudios.ourkanban.api.repo.StoredFileRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.Project;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

@RestController
@RequestMapping("/v1")
@Transactional
public class FilesController {

    private final Access access;
    private final StoredFileRepo files;
    private final FileStore store;
    private final AttachmentRepo attachments;
    private final ActivityService activity;
    private final UploadLinks uploadLinks;
    private final OAuthUrls urls;

    public FilesController(Access access, StoredFileRepo files, FileStore store, AttachmentRepo attachments, ActivityService activity,
                           UploadLinks uploadLinks, OAuthUrls urls) {
        this.access = access;
        this.files = files;
        this.store = store;
        this.attachments = attachments;
        this.activity = activity;
        this.uploadLinks = uploadLinks;
        this.urls = urls;
    }

    private Project owner(String projectId) {
        return projectId == null || projectId.isBlank() ? null : access.writable(projectId, "PROJECT_VIEW");
    }

    private Map<String, Object> created(StoredFile f, Project p) {
        if (p != null) {
            activity.event("file.uploaded").project(p.getWorkGroup().getId(), p.getId())
                    .subject("FILE", Ids.enc(Ids.FILE, f.id), f.name).data(J.obj("size", f.size, "mimeType", f.mimeType)).save();
        }
        return store.view(f);
    }

    @PostMapping(value = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireScope("files:write")
    public ResponseEntity<Object> upload(@RequestParam("file") MultipartFile file, @RequestParam(required = false) String projectId) throws IOException {
        Project p = owner(projectId);
        if (file.isEmpty()) throw ApiException.invalid("file", "empty", "the file is empty");
        StoredFile f = store.store(file.getInputStream(), file.getOriginalFilename(), file.getContentType(), access.ctx().userId, p == null ? null : p.getId());
        return ResponseEntity.status(201).body(created(f, p));
    }

    @PostMapping(value = "/files", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireScope("files:write")
    public ResponseEntity<Object> uploadJson(@RequestBody(required = false) JsonNode body) {
        Patch b = new Patch(body);
        Project p = owner(b.str("projectId"));
        if (b.str("content") != null) {
            byte[] data;
            try {
                data = Base64.getMimeDecoder().decode(b.str("content"));
            } catch (IllegalArgumentException e) {
                throw ApiException.invalid("content", "base64", "must be Base64");
            }
            if (data.length == 0) throw ApiException.invalid("content", "empty", "the file is empty");
            StoredFile f = store.store(data, b.requireStr("name"), mimeType(b), access.ctx().userId, p == null ? null : p.getId());
            return ResponseEntity.status(201).body(created(f, p));
        }
        if (b.str("url") == null) throw ApiException.invalid("url", "required", "pass url or content, or ask for an upload link with POST /files/uploads");
        String url = b.requireStr("url");
        SafeHttp.Result r;
        try {
            r = SafeHttp.request("GET", url, Map.of(), null, FileStore.MAX_BYTES, Duration.ofSeconds(30));
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid("url", "unsafe", e.getMessage());
        } catch (IOException e) {
            throw new ApiException(422, "fetch_failed", "Could not download the URL: " + e.getMessage());
        }
        if (r.status() >= 400) throw new ApiException(422, "fetch_failed", "The URL answered HTTP " + r.status());
        String name = b.str("name");
        if (name == null) {
            String path = URI.create(r.finalUrl()).getPath();
            name = path == null || path.isBlank() || path.endsWith("/") ? "download" : path.substring(path.lastIndexOf('/') + 1);
        }
        String mime = mimeType(b);
        if (mime == null && r.contentType() != null) mime = r.contentType().split(";")[0].trim();
        StoredFile f = store.store(r.body(), name, mime, access.ctx().userId, p == null ? null : p.getId());
        return ResponseEntity.status(201).body(created(f, p));
    }

    private static String mimeType(Patch b) {
        String v = b.str("mimeType", 100);
        if (v == null || v.isBlank()) return null;
        try {
            return MediaType.parseMediaType(v.trim()).toString();
        } catch (InvalidMediaTypeException e) {
            throw ApiException.invalid("mimeType", "format", "must be a MIME type such as image/png");
        }
    }

    /** For callers that can't attach a file to the call, such as MCP clients. See {@link UploadLinks}. */
    @PostMapping("/files/uploads")
    @RequireScope("files:write")
    public ResponseEntity<Object> createUpload(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Patch b = new Patch(body);
        UploadLink link = new UploadLink();
        link.name = b.requireStr("name");
        if (link.name.length() > 200) throw ApiException.invalid("name", "too_long", "must be at most 200 characters");
        link.mimeType = mimeType(b);
        link.forImport = Boolean.TRUE.equals(b.bool("forImport"));
        Project p = owner(b.str("projectId"));
        if (link.forImport && p != null) throw ApiException.invalid("projectId", "not_applicable", "files to import belong to no project");
        link.projectId = p == null ? null : p.getId();
        String url = urls.base(req) + "/api/v1/files/uploads/" + uploadLinks.create(link);
        return ResponseEntity.status(201).body(J.obj(
                "uploadUrl", url,
                "method", "PUT",
                "maxBytes", link.forImport ? FileStore.MAX_PROJECT_BYTES : FileStore.MAX_BYTES,
                "expiresAt", link.expiresAt,
                "example", "curl -T <path of the file> '" + url + "'"));
    }

    /** The body is the file itself and the link says everything else, so there is no Authorization header. */
    @PutMapping("/files/uploads/{token}")
    @RequireScope("public")
    @Transactional(rollbackFor = IOException.class)
    public ResponseEntity<Object> uploadToLink(@PathVariable String token, HttpServletRequest req) throws IOException {
        UploadLink link = uploadLinks.open(token);
        Project p = link.projectId == null ? null : access.projectById(link.projectId, "PROJECT_VIEW");
        if (p != null) access.requireNotArchived(p);
        InputStream in = req.getInputStream();
        StoredFile f = link.forImport
                ? store.storeTemporary(out -> FileStore.copy(in, out, FileStore.MAX_PROJECT_BYTES), link.name, link.mimeType, link.userId)
                : store.store(in, link.name, link.mimeType, link.userId, link.projectId);
        if (f.size == 0) {
            store.discard(f);
            throw ApiException.invalid("body", "empty", "the file is empty. Send its bytes as the body, for example with `curl -T`");
        }
        return ResponseEntity.status(201).body(created(f, p));
    }

    /** The body is the file itself: these can be much bigger than what a form upload may have. */
    @PostMapping("/files/import")
    @RequireScope("files:write")
    public ResponseEntity<Object> uploadForImport(@RequestParam(required = false) String name, HttpServletRequest req) throws IOException {
        InputStream in = req.getInputStream();
        StoredFile f = store.storeTemporary(out -> FileStore.copy(in, out, FileStore.MAX_PROJECT_BYTES),
                name == null || name.isBlank() ? "project.json" : name, "application/octet-stream", access.ctx().userId);
        if (f.size == 0) {
            store.discard(f);
            throw ApiException.invalid("body", "empty", "the file is empty");
        }
        return ResponseEntity.status(201).body(store.view(f));
    }

    @GetMapping("/files/{fileId}")
    @RequireScope("files:read")
    public Map<String, Object> get(@PathVariable String fileId) {
        StoredFile f = access.file(fileId);
        Map<String, Object> m = store.view(f);
        m.put("attachedTo", attachments.findByFileId(f.id).stream().map(a -> Ids.enc(Ids.TASK, a.taskId)).toList());
        return m;
    }

    @GetMapping("/files/{fileId}/content")
    @RequireScope("public")
    public ResponseEntity<Resource> content(@PathVariable String fileId, @RequestParam(required = false) String expires,
                                            @RequestParam(required = false) String token, HttpServletRequest req) {
        StoredFile f;
        if (token != null) {
            Long id = Ids.dec(Ids.FILE, fileId);
            if (!store.validSignature("file:" + id, expires, token)) throw new ApiException(403, "invalid_signature", "The link is invalid or has expired");
            f = files.findById(id).orElseThrow(() -> ApiException.notFound("File"));
        } else {
            ApiContext c = ApiContext.current();
            if (c == null) throw new ApiException(401, "unauthenticated", "Pass a signed link or an Authorization header");
            c.requireScope("files:read");
            f = access.file(fileId);
        }
        String etag = "\"" + f.sha256 + "\"";
        if (etag.equals(req.getHeader("If-None-Match"))) return ResponseEntity.status(304).eTag(etag).build();
        boolean inline = f.mimeType.startsWith("image/") || f.mimeType.equals("application/pdf") || f.mimeType.startsWith("text/plain");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(f.mimeType))
                .contentLength(f.size)
                .eTag(etag)
                .header(HttpHeaders.CONTENT_DISPOSITION, (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                        .filename(f.name, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(new FileSystemResource(store.path(f)));
    }

    @DeleteMapping("/files/{fileId}")
    @RequireScope("files:write")
    public ResponseEntity<Void> delete(@PathVariable String fileId) {
        StoredFile f = access.file(fileId);
        boolean own = f.ownerUserId.equals(access.ctx().userId);
        Project p = f.projectId == null ? null : access.projectById(f.projectId, "PROJECT_VIEW");
        if (!own && p != null && !p.getWorkGroup().isLeader(access.ctx().userId) && !access.has(p, "PROJECT_EDIT")) {
            throw ApiException.forbidden("Only the uploader or project editors can delete this file");
        }
        if (p != null) access.requireNotArchived(p);
        List<TaskAttachment> links = attachments.findByFileId(f.id);
        attachments.deleteAll(links);
        if (p != null) {
            activity.event("file.deleted").project(p.getWorkGroup().getId(), p.getId())
                    .subject("FILE", fileId, f.name).data(J.obj("detachedFrom", links.size())).save();
        }
        store.delete(f);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/projects/{projectId}/files")
    @RequireScope("files:read")
    public Map<String, Object> projectFiles(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ListQuery q = ListQuery.of(req);
        String mime = q.param("mimeType");
        List<StoredFile> list = files.findByProjectIdOrderByIdDesc(p.getId()).stream()
                .filter(f -> mime == null || f.mimeType.startsWith(mime)).toList();
        Map<String, Comparator<StoredFile>> sorts = Map.of(
                "createdAt", Comparator.comparing((StoredFile f) -> f.createdAt),
                "name", Comparator.comparing((StoredFile f) -> f.name.toLowerCase()),
                "size", Comparator.comparingLong((StoredFile f) -> f.size));
        return q.page(list, sorts, store::view);
    }
}
