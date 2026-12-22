package com.twinchainstudios.ourkanban.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.Hashing;
import com.twinchainstudios.ourkanban.api.core.SafeHttp;
import com.twinchainstudios.ourkanban.api.model.OAuthClient;
import com.twinchainstudios.ourkanban.api.repo.OAuthClientRepo;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds out who an OAuth client is. Two kinds are supported: clients that registered
 * themselves (RFC 7591), and clients whose id is the https URL of a document describing
 * them (Client ID Metadata Documents), which is what Claude prefers.
 */
@Service
public class OAuthClients {

    /** @param verifiedHost the site that vouches for the client, or null if it merely claims its name. */
    public record Client(String id, String name, String verifiedHost, List<String> redirectUris) {}

    private record Cached(Client client, Instant until) {}

    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");
    private static final Duration CACHE = Duration.ofMinutes(10);
    private static final int MAX_DOCUMENT = 64 * 1024;

    private final OAuthClientRepo repo;
    private final ObjectMapper mapper;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public OAuthClients(OAuthClientRepo repo, ObjectMapper mapper) {
        this.repo = repo;
        this.mapper = mapper;
    }

    /** Throws ApiException with a message for the user when the client is unknown. */
    public Client find(String clientId) {
        if (clientId == null || clientId.isBlank() || clientId.length() > 255) throw ApiException.badRequest("The app did not identify itself (client_id)");
        if (clientId.startsWith("https://")) return fromDocument(clientId);
        OAuthClient c = repo.findByClientId(clientId).orElseThrow(() ->
                ApiException.badRequest("This app is not registered with OurKanban. Remove the connection in the app and add it again."));
        return new Client(c.clientId, c.name, null, c.redirectUris.lines().toList());
    }

    public OAuthClient register(String name, List<String> redirectUris) {
        OAuthClient c = new OAuthClient();
        c.clientId = "okc_" + Hashing.randomToken(24);
        c.name = cleanName(name);
        c.redirectUris = String.join("\n", redirectUris);
        return repo.save(c);
    }

    public void used(String clientId) {
        repo.findByClientId(clientId).ifPresent(c -> c.lastUsedAt = Instant.now());
    }

    private Client fromDocument(String url) {
        Cached hit = cache.get(url);
        if (hit != null && hit.until.isAfter(Instant.now())) return hit.client;
        Client client;
        try {
            URI uri = URI.create(url);
            if (uri.getRawFragment() != null || uri.getRawPath() == null || uri.getRawPath().length() < 2) throw new IOException("not a document URL");
            JsonNode doc = mapper.readTree(fetch(url));
            if (doc == null || !url.equals(doc.path("client_id").asText())) throw new IOException("client_id does not match the URL");
            List<String> redirects = new ArrayList<>();
            for (JsonNode r : doc.path("redirect_uris")) if (validRedirect(r.asText())) redirects.add(r.asText());
            client = new Client(url, cleanName(doc.path("client_name").asText(uri.getHost())), uri.getHost(), redirects);
        } catch (IOException | IllegalArgumentException e) {
            throw ApiException.badRequest("Could not check who this app is (" + e.getMessage() + ")");
        }
        if (cache.size() > 1000) cache.clear();
        cache.put(url, new Cached(client, Instant.now().plus(CACHE)));
        return client;
    }

    /** Separate so that tests need no network. */
    protected byte[] fetch(String url) throws IOException {
        SafeHttp.Result r = SafeHttp.request("GET", url, Map.of("Accept", "application/json"), null, MAX_DOCUMENT, Duration.ofSeconds(5));
        if (r.status() != 200 || !r.finalUrl().equals(url)) throw new IOException("its description page is not available");
        return r.body();
    }

    /** https anywhere, or http on the user's own computer (RFC 8252). */
    public static boolean validRedirect(String raw) {
        try {
            if (raw == null || raw.length() > 1000) return false;
            URI u = new URI(raw);
            if (u.getHost() == null || u.getRawFragment() != null || u.getRawUserInfo() != null) return false;
            return "https".equals(u.getScheme()) || isLoopback(u);
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    public static boolean isLoopback(URI u) {
        return "http".equals(u.getScheme()) && u.getHost() != null && LOOPBACK.contains(u.getHost());
    }

    /** Exact match, except that native apps may use any port on a loopback address. */
    public static boolean redirectAllowed(Client client, String requested) {
        if (!validRedirect(requested)) return false;
        URI want = URI.create(requested);
        for (String registered : client.redirectUris()) {
            if (registered.equals(requested)) return true;
            URI have = URI.create(registered);
            if (isLoopback(want) && isLoopback(have) && want.getHost().equals(have.getHost())
                    && String.valueOf(want.getRawPath()).equals(String.valueOf(have.getRawPath()))
                    && String.valueOf(want.getRawQuery()).equals(String.valueOf(have.getRawQuery()))) return true;
        }
        return false;
    }

    private static String cleanName(String name) {
        String n = name == null ? "" : name.replaceAll("\\p{C}", "").trim();
        if (n.isEmpty()) return "Unnamed app";
        return n.length() > 100 ? n.substring(0, 100) : n;
    }
}
