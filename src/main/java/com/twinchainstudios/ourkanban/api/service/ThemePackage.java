package com.twinchainstudios.ourkanban.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.twinchainstudios.ourkanban.api.core.ApiException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The files of a theme, read from an upload and checked. The "Themes" guide in docs/api/reference.md describes the format.
 * Everything is optional except having something to show: stylesheets, a background or an overlay.
 */
public final class ThemePackage {

    public static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final long MAX_UNPACKED = 25L * 1024 * 1024;
    private static final int MAX_FILES = 300;
    private static final int MAX_CSS = 1024 * 1024;
    public static final String MANIFEST = "theme.json";

    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("css", "text/css"), Map.entry("html", "text/html"), Map.entry("js", "text/javascript"),
            Map.entry("mjs", "text/javascript"), Map.entry("json", "application/json"),
            Map.entry("txt", "text/plain"), Map.entry("md", "text/markdown"),
            Map.entry("png", "image/png"), Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"), Map.entry("webp", "image/webp"), Map.entry("avif", "image/avif"),
            Map.entry("svg", "image/svg+xml"), Map.entry("ico", "image/x-icon"),
            Map.entry("woff", "font/woff"), Map.entry("woff2", "font/woff2"), Map.entry("ttf", "font/ttf"), Map.entry("otf", "font/otf"),
            Map.entry("mp4", "video/mp4"), Map.entry("webm", "video/webm"),
            Map.entry("glb", "model/gltf-binary"), Map.entry("gltf", "model/gltf+json"), Map.entry("wasm", "application/wasm"));

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public final SortedMap<String, byte[]> files;
    public final String name;
    public final String description;
    /** "light", "dark" or null to follow each person's choice. */
    public final String mode;
    public final List<String> styles;
    public final String background;
    public final String overlay;
    public final String preview;

    private ThemePackage(SortedMap<String, byte[]> files) {
        this.files = files;
        JsonNode m = manifest();
        this.name = text(m, "name", 100);
        this.description = text(m, "description", 1000);
        this.mode = text(m, "mode", 10);
        if (mode != null && !mode.equals("light") && !mode.equals("dark")) throw bad("mode in theme.json must be \"light\" or \"dark\"");
        this.styles = styles(m);
        this.background = page(m, "background");
        this.overlay = page(m, "overlay");
        String image = text(m, "preview", 300);
        this.preview = image != null ? existing(image, "preview")
                : files.keySet().stream().filter(f -> f.matches("preview\\.(png|jpe?g|webp|gif|avif)")).findFirst().orElse(null);
        if (preview != null && !mimeType(preview).startsWith("image/")) throw bad("the preview must be an image");
        if (styles.isEmpty() && background == null && overlay == null) {
            throw bad("the theme has nothing to show: add a .css file, a background.html or an overlay.html");
        }
        compiledCss(); // reports what is wrong with the stylesheets now, not when someone opens the project
    }

    // ---------- reading ----------

    /** From an uploaded file: a zip, or a single .css file. */
    public static ThemePackage read(byte[] bytes, String fileName) {
        if (bytes.length == 0) throw bad("the file is empty");
        if (bytes.length > MAX_BYTES) throw tooLarge();
        boolean zip = bytes.length > 3 && bytes[0] == 'P' && bytes[1] == 'K';
        if (zip) return new ThemePackage(unzip(bytes));
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".css")) return of(Map.of("theme.css", bytes));
        throw bad("must be a .zip with the theme, or a single .css file");
    }

    /** From files that came one by one, with their paths. */
    public static ThemePackage of(Map<String, byte[]> input) {
        SortedMap<String, byte[]> files = new TreeMap<>();
        long total = 0;
        for (Map.Entry<String, byte[]> e : input.entrySet()) {
            total += e.getValue().length;
            if (total > MAX_UNPACKED) throw tooLarge();
            add(files, e.getKey(), e.getValue());
        }
        return new ThemePackage(files);
    }

    private static SortedMap<String, byte[]> unzip(byte[] bytes) {
        SortedMap<String, byte[]> files = new TreeMap<>();
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                // Counted as it unpacks, because the sizes a zip declares can be false.
                byte[] data = in.readNBytes((int) (MAX_UNPACKED - total) + 1);
                total += data.length;
                if (total > MAX_UNPACKED) throw tooLarge();
                if (!e.isDirectory()) add(files, e.getName().replace('\\', '/'), data);
            }
        } catch (IOException | IllegalArgumentException e) {
            throw bad("the zip can't be read: " + e.getMessage());
        }
        return withoutRootFolder(files);
    }

    private static void add(SortedMap<String, byte[]> files, String path, byte[] data) {
        String base = path.substring(path.lastIndexOf('/') + 1);
        // What macOS and Windows leave in zips.
        if (path.startsWith("__MACOSX/") || base.startsWith("._") || base.equals(".DS_Store") || base.equalsIgnoreCase("Thumbs.db") || base.equalsIgnoreCase("desktop.ini")) return;
        String clean = ThemeCss.normalize(path);
        if (clean == null || clean.isEmpty() || path.startsWith("/") || clean.length() > 200 || !clean.matches("[^\\\\:*?\"<>|#%\\p{Cntrl}]+")) {
            throw bad("has a file with a name that is not allowed: " + path);
        }
        if (mimeType(clean) == null) {
            throw bad("has a file of a type that themes can't use: " + clean + ". Allowed: " + String.join(", ", new TreeSet<>(TYPES.keySet())));
        }
        if (files.size() >= MAX_FILES) throw bad("has more than " + MAX_FILES + " files");
        if (files.putIfAbsent(clean, data) != null) throw bad("has the same file twice: " + clean);
    }

    /** Zipping a folder puts everything inside it, so a single root folder is left out. */
    private static SortedMap<String, byte[]> withoutRootFolder(SortedMap<String, byte[]> files) {
        if (files.isEmpty()) return files;
        String first = files.firstKey();
        if (!first.contains("/")) return files;
        String root = first.substring(0, first.indexOf('/') + 1);
        if (!files.keySet().stream().allMatch(f -> f.startsWith(root))) return files;
        SortedMap<String, byte[]> out = new TreeMap<>();
        files.forEach((path, data) -> out.put(path.substring(root.length()), data));
        return out;
    }

    // ---------- manifest ----------

    private JsonNode manifest() {
        byte[] raw = files.get(MANIFEST);
        if (raw == null) return MAPPER.createObjectNode();
        try {
            JsonNode m = MAPPER.readTree(raw);
            if (m != null && m.isObject()) return m;
        } catch (IOException e) {
            throw bad("theme.json is not valid JSON");
        }
        throw bad("theme.json must be a JSON object");
    }

    private static String text(JsonNode m, String field, int max) {
        JsonNode v = m.get(field);
        if (v == null || v.isNull()) return null;
        if (!v.isTextual()) throw bad(field + " in theme.json must be a text");
        String s = v.asText().trim();
        if (s.length() > max) throw bad(field + " in theme.json can have at most " + max + " characters");
        return s.isEmpty() ? null : s;
    }

    private List<String> styles(JsonNode m) {
        JsonNode v = m.get("styles");
        if (v == null || v.isNull()) return files.keySet().stream().filter(f -> !f.contains("/") && f.toLowerCase(Locale.ROOT).endsWith(".css")).toList();
        List<String> out = new ArrayList<>();
        for (JsonNode s : v.isTextual() ? List.of(v) : v) {
            String path = existing(s.asText(), "styles");
            if (!"text/css".equals(mimeType(path))) throw bad("styles in theme.json must be .css files");
            out.add(path);
        }
        return List.copyOf(out);
    }

    private String page(JsonNode m, String field) {
        String value = text(m, field, 300);
        if (value == null) return files.containsKey(field + ".html") ? field + ".html" : null;
        String path = existing(value, field);
        if (!"text/html".equals(mimeType(path))) throw bad(field + " in theme.json must be an .html file");
        return path;
    }

    private String existing(String path, String field) {
        String clean = ThemeCss.normalize(path);
        if (clean == null || !files.containsKey(clean)) throw bad(field + " in theme.json points to a file that is not in the theme: " + path);
        return clean;
    }

    // ---------- output ----------

    public static String mimeType(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? null : TYPES.get(path.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    public static boolean isText(String path) {
        String type = mimeType(path);
        return type.startsWith("text/") || type.equals("application/json") || type.equals("image/svg+xml") || type.equals("model/gltf+json");
    }

    /** All the stylesheets in order, ready for the page of the app. */
    public String compiledCss() {
        StringBuilder css = new StringBuilder();
        for (String path : styles) {
            String source = new String(files.get(path), StandardCharsets.UTF_8);
            if (source.startsWith("\uFEFF")) source = source.substring(1);
            css.append(ThemeCss.compile(source, path, files.keySet())).append('\n');
            if (css.length() > MAX_CSS) throw bad("the stylesheets can have at most 1 MB in total");
        }
        return css.toString();
    }

    public byte[] toZip() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                ZipEntry entry = new ZipEntry(e.getKey());
                entry.setTime(0); // the same files always give the same zip
                zip.putNextEntry(entry);
                zip.write(e.getValue());
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        if (out.size() > MAX_BYTES) throw tooLarge();
        return out.toByteArray();
    }

    private static ApiException bad(String problem) {
        return ApiException.invalid("file", "theme", problem);
    }

    private static ApiException tooLarge() {
        return new ApiException(413, "payload_too_large", "Themes can have at most 10 MB, or 25 MB unpacked");
    }
}
