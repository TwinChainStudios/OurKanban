package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.Hashing;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.model.StoredFile;
import com.twinchainstudios.ourkanban.api.repo.StoredFileRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Private file storage for API uploads and generated exports. Files are never served as
 * static resources: downloads go through /v1/files/{id}/content with a session/API token
 * or a short-lived signed link.
 */
@Service
public class FileStore {

    public static final long MAX_BYTES = 20L * 1024 * 1024;
    /** A whole project in one file. Cloudflare, which our domain goes through, stops at 100 MB. */
    public static final long MAX_PROJECT_BYTES = 95L * 1024 * 1024;
    private static final Duration TEMPORARY = Duration.ofHours(24);
    private static final int MAX_TEMPORARY_PER_USER = 5;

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
        return write(out -> copy(in, out, MAX_BYTES), name, mimeType, ownerUserId, projectId, null);
    }

    /** Something that writes a file's content. */
    public interface Content {
        void writeTo(OutputStream out) throws IOException;
    }

    /**
     * A file only its owner can read, deleted after a day: an export to download, or an upload
     * to import. Each user keeps the newest few, so they cannot fill the disk.
     */
    public StoredFile storeTemporary(Content content, String name, String mimeType, Long ownerUserId) {
        StoredFile f = write(content, name, mimeType, ownerUserId, null, Instant.now().plus(TEMPORARY));
        repo.findByOwnerUserIdAndExpiresAtNotNullOrderByIdDesc(ownerUserId).stream()
                .skip(MAX_TEMPORARY_PER_USER).forEach(this::delete);
        return f;
    }

    public int purgeTemporary(Instant now) {
        List<StoredFile> expired = repo.findByExpiresAtBefore(now);
        expired.forEach(this::delete);
        return expired.size();
    }

    private StoredFile write(Content content, String name, String mimeType, Long ownerUserId, Long projectId, Instant expiresAt) {
        String key = Hashing.randomToken(32);
        Path target = root.resolve(key);
        boolean stored = false;
        try {
            Files.createDirectories(root);
            MessageDigest sha256 = Hashing.sha256Digest();
            try (OutputStream out = new BufferedOutputStream(new DigestOutputStream(Files.newOutputStream(target), sha256))) {
                content.writeTo(out);
            }
            StoredFile f = new StoredFile();
            f.ownerUserId = ownerUserId;
            f.projectId = projectId;
            f.name = sanitize(name);
            f.mimeType = mimeType == null || mimeType.isBlank() ? guessType(name) : mimeType;
            f.size = Files.size(target);
            f.storagePath = key;
            f.sha256 = HexFormat.of().formatHex(sha256.digest());
            f.expiresAt = expiresAt;
            f = repo.save(f);
            stored = true;
            return f;
        } catch (IOException e) {
            throw new IllegalStateException("Could not store file", e);
        } finally {
            if (!stored) discard(target);
        }
    }

    /** Copies a stream, refusing it as soon as it is too long. */
    public static void copy(InputStream in, OutputStream out, long maxBytes) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        long total = 0;
        for (int n; (n = in.read(buffer)) > 0; ) {
            total += n;
            if (total > maxBytes) {
                throw new ApiException(413, "payload_too_large", "Files can be at most " + maxBytes / (1024 * 1024) + " MB");
            }
            out.write(buffer, 0, n);
        }
    }

    /** Removes the content of a file whose row was never committed. */
    public void discard(StoredFile f) {
        discard(path(f));
    }

    private static void discard(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // nothing refers to it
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

    private static String guessType(String name) {
        return MediaTypeFactory.getMediaType(name).map(MediaType::toString).orElse("application/octet-stream");
    }

    private static String sanitize(String name) {
        if (name == null || name.isBlank()) return "file";
        String n = name.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_");
        return n.length() > 200 ? n.substring(n.length() - 200) : n;
    }

    public String signedUrl(StoredFile f) {
        return "/api/v1/files/" + Ids.enc(Ids.FILE, f.id) + "/content?" + signature("file:" + f.id);
    }

    /** The query that lets a link to {@code subject} (such as "file:12") be downloaded for an hour without a token. */
    public String signature(String subject) {
        long expires = Instant.now().plusSeconds(3600).getEpochSecond();
        return "expires=" + expires + "&token=" + sign(subject, expires);
    }

    public boolean validSignature(String subject, String expires, String token) {
        if (expires == null || token == null) return false;
        try {
            long exp = Long.parseLong(expires);
            return exp > Instant.now().getEpochSecond() && Hashing.safeEquals(sign(subject, exp), token);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String sign(String subject, long expires) {
        return Hashing.hmacSha256Hex(signingSecret, subject + ":" + expires).substring(0, 32);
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
                "createdAt", f.createdAt,
                "expiresAt", f.expiresAt);
    }
}
