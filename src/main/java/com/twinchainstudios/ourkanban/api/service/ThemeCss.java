package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiException;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Set;

/**
 * Prepares a theme's stylesheet for the page of the app. Themes may use all of CSS except loading
 * anything from another site: with attribute selectors, that is enough to send out what people type.
 * The page's Content-Security-Policy can't stop it, because it allows images from any https site.
 *
 * It reads the CSS token by token, like browsers do, because a search for "url(" misses escapes
 * ({@code \75rl(}) and strings that become addresses ({@code image-set("...")}). References to files
 * of the theme come out as {@code url("theme-asset:path")}, which the browser side replaces.
 */
public final class ThemeCss {

    public static final String ASSET_PREFIX = "theme-asset:";

    /** Functions in which a plain string is an address. */
    private static final Set<String> ADDRESS_FUNCTIONS = Set.of("image-set", "image", "src");
    /** What may be inside them. Not var() or attr(), whose value can be a string from elsewhere. */
    private static final Set<String> INSIDE_ADDRESS_FUNCTIONS = Set.of("url", "type", "calc", "rgb", "rgba", "hsl", "hsla",
            "oklch", "oklab", "linear-gradient", "radial-gradient", "conic-gradient",
            "repeating-linear-gradient", "repeating-radial-gradient", "repeating-conic-gradient");

    private final String css;
    private final String file;
    private final Set<String> files;
    private final StringBuilder out;
    private final Deque<String> open = new ArrayDeque<>();
    private int i;

    private ThemeCss(String css, String file, Set<String> files) {
        this.css = css.replace("\r\n", "\n").replace('\r', '\n').replace('\f', '\n').replace('\0', '\uFFFD');
        this.file = file;
        this.files = files;
        this.out = new StringBuilder(this.css.length() + 64);
    }

    /**
     * @param file  path of the stylesheet in the theme, which its relative addresses start from
     * @param files every path in the theme
     */
    public static String compile(String css, String file, Set<String> files) {
        return new ThemeCss(css, file, files).run();
    }

    private String run() {
        while (i < css.length()) {
            char c = css.charAt(i);
            if (c == '/' && peek(1) == '*') {
                int end = css.indexOf("*/", i + 2);
                if (end < 0) throw error("has a comment that is never closed");
                out.append("/**/");
                i = end + 2;
            } else if (c == '"' || c == '\'') {
                int start = i;
                String value = string();
                if (isAddress()) address(value);
                else out.append(css, start, i);
            } else if (isNameChar(c) || startsEscape(i)) {
                name();
            } else {
                if (c == '(' || c == '[' || c == '{') open.push(String.valueOf(c));
                else if (c == ')' || c == ']' || c == '}') close(c);
                out.append(c);
                i++;
            }
        }
        // Left open, it would also change how the next stylesheet is read.
        if (!open.isEmpty()) throw error("has a { or a ( that is never closed");
        return out.toString();
    }

    private void name() {
        int start = i;
        boolean atRule = start > 0 && css.charAt(start - 1) == '@';
        StringBuilder decoded = new StringBuilder();
        while (i < css.length() && (isNameChar(css.charAt(i)) || startsEscape(i))) {
            if (css.charAt(i) == '\\') decoded.appendCodePoint(escape());
            else decoded.append(css.charAt(i++));
        }
        String name = decoded.toString().toLowerCase(Locale.ROOT);
        if (atRule && name.equals("import")) {
            throw error("uses @import. Add the other file to `styles` in theme.json instead");
        }
        if (peek(0) != '(') {
            out.append(css, start, i);
            return;
        }
        i++;
        if (inAddressFunction() && !INSIDE_ADDRESS_FUNCTIONS.contains(name)) {
            throw error("uses " + name + "() inside a function that loads images, which is not allowed");
        }
        // Browsers disagree on where some names start, so anything that ends like one of these counts.
        if (name.endsWith("url")) {
            if (!name.equals("url")) throw error("uses the unknown function " + name + "()");
            url();
            return;
        }
        boolean loads = ADDRESS_FUNCTIONS.stream().anyMatch(name::endsWith);
        open.push(loads ? "address" : name.equals("type") ? "type" : "(");
        out.append(css, start, i);
    }

    /** The rest of a url( token or function. */
    private void url() {
        skipSpaces();
        String value;
        if (peek(0) == '"' || peek(0) == '\'') {
            value = string();
            skipSpaces();
            if (peek(0) != ')') throw error("has a url() that can't be read");
        } else {
            StringBuilder raw = new StringBuilder();
            while (i < css.length() && peek(0) != ')') {
                char c = css.charAt(i);
                if (isSpace(c)) {
                    skipSpaces();
                    if (peek(0) != ')') throw error("has a url() that can't be read");
                } else if (c == '\\' && startsEscape(i)) {
                    raw.appendCodePoint(escape());
                } else if (c == '"' || c == '\'' || c == '(' || c == '\\' || c < ' ' || c == 127) {
                    throw error("has a url() that can't be read");
                } else {
                    raw.append(c);
                    i++;
                }
            }
            if (i >= css.length()) throw error("has a url() that is never closed");
            value = raw.toString();
        }
        i++;
        address(value);
    }

    private void address(String raw) {
        String value = raw.strip();
        String result;
        if (value.isEmpty() || value.startsWith("#") || value.regionMatches(true, 0, "data:", 0, 5)) {
            result = value;
        } else {
            int hash = value.indexOf('#');
            String fragment = hash < 0 ? "" : value.substring(hash);
            String path = resolve(hash < 0 ? value : value.substring(0, hash));
            if (!fragment.matches("(#[\\w-]*)?")) throw error("has an address with an invalid fragment: " + shorten(value));
            result = ASSET_PREFIX + path + fragment;
        }
        out.append("url(\"");
        for (char c : result.toCharArray()) {
            if (c == '"' || c == '\\' || c < ' ') out.append('\\').append(Integer.toHexString(c)).append(' ');
            else out.append(c);
        }
        out.append("\")");
    }

    private String resolve(String value) {
        if (value.contains(":") || value.startsWith("/") || value.contains("\\")) {
            throw error("loads " + shorten(value) + ". Themes can't load anything from outside: put the file in the zip and use its relative path");
        }
        int query = value.indexOf('?');
        String relative = query < 0 ? value : value.substring(0, query);
        String base = file.contains("/") ? file.substring(0, file.lastIndexOf('/') + 1) : "";
        String path = normalize(base + relative);
        if (path != null && files.contains(path)) return path;
        try {
            path = normalize(base + URLDecoder.decode(relative.replace("+", "%2B"), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            path = null;
        }
        if (path != null && files.contains(path)) return path;
        throw error("uses " + shorten(value) + ", which is not in the theme");
    }

    /** Resolves "." and "..", or null if it leaves the theme. */
    static String normalize(String path) {
        Deque<String> parts = new ArrayDeque<>();
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (parts.pollLast() == null) return null;
            } else {
                parts.addLast(part);
            }
        }
        return String.join("/", parts);
    }

    private String string() {
        char quote = css.charAt(i++);
        StringBuilder value = new StringBuilder();
        while (i < css.length()) {
            char c = css.charAt(i);
            if (c == quote) {
                i++;
                return value.toString();
            }
            if (c == '\n') break;
            if (c == '\\') {
                if (i + 1 < css.length() && css.charAt(i + 1) == '\n') i += 2;
                else if (i + 1 >= css.length()) break;
                else value.appendCodePoint(escape());
            } else {
                value.append(c);
                i++;
            }
        }
        throw error("has a text in quotes that is never closed");
    }

    /** Reads an escape. The caller has checked that it is one. */
    private int escape() {
        i++;
        int start = i;
        while (i < css.length() && i - start < 6 && Character.digit(css.charAt(i), 16) >= 0 && css.charAt(i) < 128) i++;
        if (i == start) {
            int c = css.codePointAt(i);
            i += Character.charCount(c);
            return c;
        }
        int code = Integer.parseInt(css.substring(start, i), 16);
        if (i < css.length() && isSpace(css.charAt(i))) i++;
        return code == 0 || code > 0x10FFFF || code >= 0xD800 && code <= 0xDFFF ? 0xFFFD : code;
    }

    private boolean startsEscape(int at) {
        return css.charAt(at) == '\\' && at + 1 < css.length() && css.charAt(at + 1) != '\n';
    }

    /** True for a string that a browser would load. */
    private boolean isAddress() {
        return inAddressFunction() && !"type".equals(open.peek());
    }

    private boolean inAddressFunction() {
        return open.contains("address");
    }

    /** Like browsers, a closer that does not match what is open closes nothing. */
    private void close(char c) {
        String top = open.peek();
        if (top == null) return;
        char opener = top.equals("[") || top.equals("{") ? top.charAt(0) : '(';
        if (c == ')' && opener == '(' || c == ']' && opener == '[' || c == '}' && opener == '{') open.pop();
    }

    private void skipSpaces() {
        while (i < css.length() && isSpace(css.charAt(i))) i++;
    }

    private char peek(int ahead) {
        return i + ahead < css.length() ? css.charAt(i + ahead) : '\0';
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n';
    }

    private static boolean isNameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '_' || c >= 128;
    }

    private static String shorten(String s) {
        return s.length() > 80 ? s.substring(0, 77) + "..." : s;
    }

    private ApiException error(String problem) {
        int line = 1 + (int) css.substring(0, Math.min(i, css.length())).chars().filter(c -> c == '\n').count();
        return ApiException.invalid("file", "css", file + ", line " + line + ", " + problem);
    }
}
