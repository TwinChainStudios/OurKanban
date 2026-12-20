package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.Hashing;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.model.StoredFile;
import com.twinchainstudios.ourkanban.api.repo.StoredFileRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Map;

/**
 * Private file storage for API uploads and generated exports. Files are never served as
 * static resources: downloads go through /v1/files/{id}/content with a session/API token
 * or a short-lived signed link.
 */
@Service
public class FileStore {

    public static final long MAX_BYTES = 50L * 1024 * 1024;

    private final StoredFileRepo repo;
    private final Path root;
    private final String signingSecret;

    public FileStore(StoredFileRepo repo, @Value("${app.upload-dir-files:${java.io.tmpdir}/ourkanban-files}") String dir,
                     @Value("${jwt.secret}") String signingSecret) {
        this.repo = repo;
        this.root = Path.of(dir);
        this.signingSecret = signingSecret;
    }

    public StoredFile store(InputStream in, String name, String mimeType, Long ownerUserId, Long projectId) {
        try {
            Files.createDirectories(root);
            String key = Hashing.randomToken(32);
            Path target = root.resolve(key);
            long size = Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            if (size > MAX_BYTES) {
                Files.deleteIfExists(target);
                throw new ApiException(413, "payload_too_large", "Files can be at most 50 MB");
            }
            StoredFile f = new StoredFile();
            f.ownerUserId = ownerUserId;
            f.projectId = projectId;
            f.name = sanitize(name);
            f.mimeType = mimeType == null || mimeType.isBlank() ? "application/octet-stream" : mimeType;
            f.size = size;
            f.storagePath = key;
            f.sha256 = Hashing.sha256(Files.readAllBytes(target));
            return repo.save(f);
        } catch (IOException e) {
            throw new IllegalStateException("Could not store file", e);
        }
    }

    public StoredFile store(byte[] bytes, String name, String mimeType, Long ownerUserId, Long projectId) {
        return store(new java.io.ByteArrayInputStream(bytes), name, mimeType, ownerUserId, projectId);
    }

    public Path path(StoredFile f) {
        return root.resolve(f.storagePath);
    }

    public byte[] read(StoredFile f) {
        try {
            return Files.readAllBytes(path(f));
        } catch (IOException e) {
            throw ApiException.notFound("File content");
        }
    }

    public void delete(StoredFile f) {
        try {
            Files.deleteIfExists(path(f));
        } catch (IOException ignored) {
            // the row is what matters
        }
        repo.delete(f);
    }

    private static String sanitize(String name) {
        if (name == null || name.isBlank()) return "file";
        String n = name.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_");
        return n.length() > 200 ? n.substring(n.length() - 200) : n;
    }

    public String signedUrl(StoredFile f) {
        long expires = Instant.now().plusSeconds(3600).getEpochSecond();
        return "/api/v1/files/" + Ids.enc(Ids.FILE, f.id) + "/content?expires=" + expires + "&token=" + sign(f.id, expires);
    }

    public boolean validSignature(Long fileId, String expires, String token) {
        if (expires == null || token == null) return false;
        try {
            long exp = Long.parseLong(expires);
            return exp > Instant.now().getEpochSecond() && Hashing.safeEquals(sign(fileId, exp), token);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String sign(Long fileId, long expires) {
        return Hashing.hmacSha256Hex(signingSecret, "file:" + fileId + ":" + expires).substring(0, 32);
    }

    public Map<String, Object> view(StoredFile f) {
        String url = signedUrl(f);
        return J.obj(
                "id", Ids.enc(Ids.FILE, f.id),
                "name", f.name,
                "mimeType", f.mimeType,
                "size", f.size,
                "projectId", Ids.enc(Ids.PROJECT, f.projectId),
                "url", url,
                "thumbnailUrl", f.mimeType.startsWith("image/") ? url : null,
                "sha256", f.sha256,
                "createdAt", f.createdAt);
    }
}
