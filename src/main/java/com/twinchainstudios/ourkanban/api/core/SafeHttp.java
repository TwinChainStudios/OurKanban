package com.twinchainstudios.ourkanban.api.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Outbound HTTP to user-supplied URLs (file imports, webhooks) with SSRF protection:
 * only http(s), only public addresses, redirects re-checked hop by hop, bounded size and time.
 */
public final class SafeHttp {
    private SafeHttp() {}

    public record Result(int status, String contentType, byte[] body, String finalUrl) {}

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /** Throws IllegalArgumentException when the URL is not a public http(s) address. */
    public static URI check(String raw) {
        URI uri;
        try {
            uri = new URI(raw.trim());
        } catch (URISyntaxException | NullPointerException e) {
            throw new IllegalArgumentException("not a valid URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!scheme.equals("http") && !scheme.equals("https")) throw new IllegalArgumentException("only http and https URLs are allowed");
        if (uri.getHost() == null || uri.getUserInfo() != null) throw new IllegalArgumentException("the URL needs a host and no credentials");
        try {
            for (InetAddress a : InetAddress.getAllByName(uri.getHost())) {
                if (!isPublic(a)) throw new IllegalArgumentException("the URL points to a private or local address");
            }
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("the host could not be resolved");
        }
        return uri;
    }

    public static boolean isPublic(InetAddress a) {
        if (a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        if (b.length == 4) {
            int b0 = b[0] & 0xff, b1 = b[1] & 0xff;
            if (b0 == 0 || b0 == 100 && b1 >= 64 && b1 <= 127 || b0 == 192 && b1 == 0 || b0 == 198 && (b1 == 18 || b1 == 19) || b0 >= 224) return false;
        } else if (b.length == 16) {
            if ((b[0] & 0xfe) == 0xfc) return false; // fc00::/7 unique local
        }
        return true;
    }

    public static Result request(String method, String url, Map<String, String> headers, byte[] body, long maxBytes, Duration timeout) throws IOException {
        String current = url;
        for (int hop = 0; hop < 4; hop++) {
            URI uri = check(current);
            HttpRequest.Builder rb = HttpRequest.newBuilder(uri).timeout(timeout).header("User-Agent", "OurKanban/1.0");
            if (headers != null) headers.forEach(rb::header);
            rb.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
            HttpResponse<InputStream> res;
            try {
                res = CLIENT.send(rb.build(), HttpResponse.BodyHandlers.ofInputStream());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted");
            }
            int status = res.statusCode();
            if (status >= 300 && status < 400 && res.headers().firstValue("location").isPresent() && method.equals("GET")) {
                res.body().close();
                current = uri.resolve(res.headers().firstValue("location").get()).toString();
                continue;
            }
            try (InputStream in = res.body()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > maxBytes) throw new IOException("response larger than " + maxBytes + " bytes");
                    out.write(buf, 0, n);
                }
                return new Result(status, res.headers().firstValue("content-type").orElse(null), out.toByteArray(), current);
            }
        }
        throw new IOException("too many redirects");
    }
}
