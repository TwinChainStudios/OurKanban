package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.OAuthClient;
import com.twinchainstudios.ourkanban.api.service.OAuthClients;
import com.twinchainstudios.ourkanban.api.service.OAuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * OAuth 2.1 authorization server for third-party apps such as Claude: authorization code
 * with PKCE, public clients only, rotating refresh tokens. The consent screen is the web
 * app's /oauth/authorize page, which calls GET and POST /v1/oauth/authorize.
 */
@RestController
public class OAuthController {

    private static final List<String> SCOPES = List.of("read", "write");

    private final OAuthUrls urls;
    private final OAuthClients clients;
    private final OAuthService oauth;

    public OAuthController(OAuthUrls urls, OAuthClients clients, OAuthService oauth) {
        this.urls = urls;
        this.clients = clients;
        this.oauth = oauth;
    }

    // ---- Discovery

    /** RFC 9728. The suffixed address describes the MCP server; the bare one is a fallback clients try. */
    @GetMapping({OAuthUrls.RESOURCE_METADATA, OAuthUrls.RESOURCE_METADATA + OAuthUrls.MCP})
    public Map<String, Object> resourceMetadata(HttpServletRequest req) {
        String base = urls.base(req);
        return J.obj("resource", base + OAuthUrls.MCP, "resource_name", "OurKanban",
                "authorization_servers", List.of(base), "scopes_supported", SCOPES,
                "bearer_methods_supported", List.of("header"), "resource_documentation", base + "/docs/api");
    }

    /** RFC 8414. */
    @GetMapping("/.well-known/oauth-authorization-server")
    public Map<String, Object> serverMetadata(HttpServletRequest req) {
        String base = urls.base(req);
        return J.obj("issuer", base,
                "authorization_endpoint", base + "/oauth/authorize",
                "token_endpoint", base + "/api/v1/oauth/token",
                "registration_endpoint", base + "/api/v1/oauth/register",
                "revocation_endpoint", base + "/api/v1/oauth/revoke",
                "scopes_supported", SCOPES,
                "response_types_supported", List.of("code"),
                "grant_types_supported", List.of("authorization_code", "refresh_token"),
                "token_endpoint_auth_methods_supported", List.of("none"),
                "revocation_endpoint_auth_methods_supported", List.of("none"),
                "code_challenge_methods_supported", List.of("S256"),
                "client_id_metadata_document_supported", true,
                "authorization_response_iss_parameter_supported", true);
    }

    // ---- Consent screen

    /** A checked authorization request. */
    private record Ask(OAuthClients.Client client, String redirectUri, String challenge, String state, boolean write, String resource) {}

    /**
     * Problems are shown to the user and never sent to redirect_uri: anyone can register an
     * app, so redirecting without the user's consent would let our address be used to
     * disguise links to other sites.
     */
    private Ask check(Map<String, String> p) {
        if (ApiContext.require().isScoped()) {
            throw ApiException.forbidden("Only a signed-in user can approve an app");
        }
        OAuthClients.Client client = clients.find(p.get("client_id"));
        String redirect = p.get("redirect_uri");
        if (!OAuthClients.redirectAllowed(client, redirect)) throw ApiException.badRequest("The app asked to return to an address it has not registered");
        if (!"code".equals(p.get("response_type"))) throw ApiException.badRequest("The app must use response_type=code");
        String challenge = p.get("code_challenge");
        if (!"S256".equals(p.get("code_challenge_method")) || challenge == null || !challenge.matches("[A-Za-z0-9_-]{43}")) {
            throw ApiException.badRequest("The app must use PKCE with S256");
        }
        String resource = p.get("resource");
        if (resource == null || resource.isBlank() || urls.isApi(resource)) resource = null;
        else if (!urls.isMcp(resource)) throw ApiException.badRequest("The app asked for access to a different service");
        String scope = p.get("scope");
        List<String> asked = scope == null || scope.isBlank() ? SCOPES : List.of(scope.trim().split("\\s+"));
        return new Ask(client, redirect, challenge, p.get("state"), asked.contains("write"), resource);
    }

    @GetMapping("/v1/oauth/authorize")
    @RequireScope("any")
    public Map<String, Object> consent(@RequestParam Map<String, String> params) {
        Ask a = check(params);
        URI redirect = URI.create(a.redirectUri());
        return J.obj("appName", a.client().name(), "verifiedHost", a.client().verifiedHost(),
                "redirectHost", redirect.getHost(), "local", OAuthClients.isLoopback(redirect), "canWrite", a.write());
    }

    /** Body: the page's query parameters under `request`, and `decision`: deny, read or write. */
    @PostMapping("/v1/oauth/authorize")
    @RequireScope("any")
    public Map<String, Object> decide(@RequestBody JsonNode body, HttpServletRequest req) {
        Map<String, String> params = new HashMap<>();
        body.path("request").fields().forEachRemaining(f -> params.put(f.getKey(), f.getValue().asText()));
        Ask a = check(params);
        String decision = body.path("decision").asText();
        String result = switch (decision) {
            case "deny" -> "error=access_denied";
            case "read", "write" -> {
                String scopes = decision.equals("write") && a.write() ? "read,write" : "read";
                yield "code=" + oauth.approve(a.client(), a.redirectUri(), a.challenge(), scopes, a.resource());
            }
            default -> throw ApiException.badRequest("decision must be deny, read or write");
        };
        String to = a.redirectUri() + (a.redirectUri().contains("?") ? "&" : "?") + result
                + (a.state() == null ? "" : "&state=" + enc(a.state())) + "&iss=" + enc(urls.base(req));
        return J.obj("redirectTo", to);
    }

    // ---- Endpoints called by the app itself

    /** RFC 7591. Open to anyone, as MCP clients need; a registered app can do nothing until a user approves it. */
    @PostMapping("/v1/oauth/register")
    @RequireScope("public")
    public ResponseEntity<Object> register(@RequestBody(required = false) JsonNode body) {
        List<String> redirects = new ArrayList<>();
        if (body != null) for (JsonNode r : body.path("redirect_uris")) redirects.add(r.asText());
        if (redirects.isEmpty() || redirects.size() > 10 || !redirects.stream().allMatch(OAuthClients::validRedirect)) {
            return error("invalid_redirect_uri", "redirect_uris must list 1 to 10 https addresses, or http ones on localhost");
        }
        OAuthClient c = clients.register(body.path("client_name").asText(null), redirects);
        return noStore(HttpStatus.CREATED).body(J.obj("client_id", c.clientId, "client_id_issued_at", c.createdAt.getEpochSecond(),
                "client_name", c.name, "redirect_uris", redirects, "token_endpoint_auth_method", "none",
                "grant_types", List.of("authorization_code", "refresh_token"), "response_types", List.of("code")));
    }

    @PostMapping(value = "/v1/oauth/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @RequireScope("public")
    public ResponseEntity<Object> token(@RequestParam Map<String, String> p) {
        String grantType = p.getOrDefault("grant_type", "");
        OAuthService.Outcome o;
        switch (grantType) {
            case "authorization_code" -> {
                if (missing(p, "code", "client_id", "code_verifier")) {
                    return error("invalid_request", "code, client_id and code_verifier are required");
                }
                o = oauth.exchange(p.get("code"), p.get("client_id"), p.get("redirect_uri"), p.get("code_verifier"));
            }
            case "refresh_token" -> {
                if (missing(p, "refresh_token", "client_id")) return error("invalid_request", "refresh_token and client_id are required");
                o = oauth.refresh(p.get("refresh_token"), p.get("client_id"));
            }
            default -> {
                return error("unsupported_grant_type", "Use authorization_code or refresh_token");
            }
        }
        return o.error() != null ? error(o.error(), o.description()) : noStore(HttpStatus.OK).body(o.tokens());
    }

    @PostMapping(value = "/v1/oauth/revoke", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @RequireScope("public")
    public ResponseEntity<Object> revoke(@RequestParam Map<String, String> p) {
        if (missing(p, "token", "client_id")) return error("invalid_request", "token and client_id are required");
        oauth.revoke(p.get("token"), p.get("client_id"));
        return noStore(HttpStatus.OK).build();
    }

    private static boolean missing(Map<String, String> p, String... names) {
        return Arrays.stream(names).anyMatch(n -> p.get(n) == null || p.get(n).isBlank());
    }

    private static ResponseEntity.BodyBuilder noStore(HttpStatus status) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store");
    }

    private static ResponseEntity<Object> error(String code, String description) {
        return noStore(HttpStatus.BAD_REQUEST).body(J.obj("error", code, "error_description", description));
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
