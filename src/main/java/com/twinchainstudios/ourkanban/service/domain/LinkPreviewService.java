package com.twinchainstudios.ourkanban.service.domain;


import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.LinkPreviewDto;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class LinkPreviewService {

    private static final Duration CACHE_TTL = Duration.ofHours(1);
    private static final Duration FETCH_TIMEOUT = Duration.ofSeconds(6);
    private static final int MAX_BYTES = 500_000; // don't download more than ~500KB of HTML
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_CACHE_ENTRIES = 1_000;

    private final Map<String, CachedEntry> cache = new ConcurrentHashMap<>();

    private record CachedEntry(LinkPreviewDto dto, Instant expiresAt) {}

    public LinkPreviewDto fetchPreview(String rawUrl) {
        CachedEntry cached = cache.get(rawUrl);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.dto();
        }
        LinkPreviewDto dto = scrape(validateAndParse(rawUrl));
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            cache.clear(); // crude bound so the cache can't grow without limit
        }
        cache.put(rawUrl, new CachedEntry(dto, Instant.now().plus(CACHE_TTL)));
        return dto;
    }

    /**
     * Only http(s) URLs with a host are accepted. Used both for previews and for
     * validating link elements before they are saved.
     */
    public static URI parseWebUrl(String rawUrl) {
        String candidate = rawUrl == null ? "" : rawUrl.trim();
        if (!candidate.isEmpty() && !candidate.contains("://")) {
            candidate = "https://" + candidate; // people often paste "example.com"
        }
        URI uri;
        try {
            uri = new URI(candidate);
        } catch (URISyntaxException e) {
            throw new ForbiddenOperationException("Not a valid URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new ForbiddenOperationException("Only http/https links are supported");
        }
        if (uri.getHost() == null) {
            throw new ForbiddenOperationException("Not a valid URL");
        }
        return uri;
    }

    private URI validateAndParse(String rawUrl) {
        URI uri = parseWebUrl(rawUrl);
        requirePublicHost(uri.getHost());
        return uri;
    }

    /**
     * SSRF guard: refuse to fetch anything whose host resolves (on any of its addresses)
     * to a private, loopback, link-local, multicast or other internal range. This covers
     * Docker service names (mysql, backend) and cloud metadata endpoints.
     */
    private void requirePublicHost(String host) {
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new ForbiddenOperationException("Could not resolve that URL");
        }
        for (InetAddress a : addresses) {
            if (isInternal(a)) {
                throw new ForbiddenOperationException("That URL can't be previewed");
            }
        }
    }

    private static boolean isInternal(InetAddress a) {
        if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
                || a.isAnyLocalAddress() || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet6Address) {
            return (b[0] & 0xFE) == 0xFC; // fc00::/7 unique local
        }
        int first = b[0] & 0xFF, second = b[1] & 0xFF;
        return first == 0                                  // 0.0.0.0/8
                || (first == 100 && second >= 64 && second <= 127) // 100.64.0.0/10 carrier-grade NAT
                || (first == 198 && (second == 18 || second == 19)); // 198.18.0.0/15 benchmarking
    }

    /**
     * Follows redirects by hand so every hop is re-validated; letting Jsoup follow them
     * would let a public URL bounce the server to an internal address.
     */
    private LinkPreviewDto scrape(URI uri) {
        Document doc = null;
        URI current = uri;
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS && doc == null; hop++) {
                Connection.Response res = Jsoup.connect(current.toString())
                        .timeout((int) FETCH_TIMEOUT.toMillis())
                        .maxBodySize(MAX_BYTES)
                        .userAgent("Mozilla/5.0 (compatible; OurKanbanLinkPreview/1.0)")
                        .followRedirects(false)
                        .ignoreHttpErrors(true)
                        .execute();
                int status = res.statusCode();
                if (status >= 300 && status < 400 && res.hasHeader("Location")) {
                    current = validateAndParse(current.resolve(res.header("Location")).toString());
                } else if (status >= 200 && status < 300) {
                    doc = res.parse();
                } else {
                    break;
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            throw new ForbiddenOperationException("Could not load a preview for that link");
        }
        if (doc == null) {
            throw new ForbiddenOperationException("Could not load a preview for that link");
        }

        String title = firstNonBlank(metaContent(doc, "og:title"), doc.title());
        String description = firstNonBlank(metaContent(doc, "og:description"), metaNameContent(doc, "description"));
        String image = metaContent(doc, "og:image");
        String siteName = firstNonBlank(metaContent(doc, "og:site_name"), current.getHost());

        // Relative image URLs are common: resolve against the final URL after redirects.
        if (image != null && !image.isBlank()) {
            try {
                image = current.resolve(image).toString();
            } catch (IllegalArgumentException e) {
                image = null;
            }
        }
        return new LinkPreviewDto(title, description, image, siteName, uri.toString());
    }

    private String metaContent(Document doc, String property) {
        var el = doc.selectFirst("meta[property=" + property + "]");
        return el != null ? el.attr("content") : null;
    }

    private String metaNameContent(Document doc, String name) {
        var el = doc.selectFirst("meta[name=" + name + "]");
        return el != null ? el.attr("content") : null;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}