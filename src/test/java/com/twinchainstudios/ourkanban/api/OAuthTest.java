package com.twinchainstudios.ourkanban.api;

import com.twinchainstudios.ourkanban.api.core.Hashing;
import com.twinchainstudios.ourkanban.api.model.OAuthToken;
import com.twinchainstudios.ourkanban.api.repo.OAuthTokenRepo;
import com.twinchainstudios.ourkanban.api.service.OAuthClients;
import com.twinchainstudios.ourkanban.api.service.OAuthService;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The whole connection flow as Claude runs it, and the ways it must refuse to work. */
class OAuthTest extends ApiTestSupport {

    private static final String CLAUDE = "https://claude.ai/api/mcp/auth_callback";
    private static final String SITE = "http://localhost:5173";
    private static final String MCP = SITE + "/api/v1/mcp";
    private static final String VERIFIER = "v".repeat(43);

    @Autowired private OAuthTokenRepo tokens;
    @Autowired private OAuthService oauth;

    private String register(String redirect) throws Exception {
        Res r = call(null, "POST", "/v1/oauth/register", Map.of("client_name", "Claude", "redirect_uris", List.of(redirect)));
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.str("/token_endpoint_auth_method")).isEqualTo("none");
        return r.str("/client_id");
    }

    private Map<String, String> ask(String client, String redirect) {
        return new HashMap<>(Map.of("response_type", "code", "client_id", client, "redirect_uri", redirect, "state", "a b&c",
                "scope", "read write", "code_challenge", OAuthService.s256(VERIFIER), "code_challenge_method", "S256", "resource", MCP));
    }

    private Res decide(String auth, Map<String, String> ask, String decision) throws Exception {
        return call(auth, "POST", "/v1/oauth/authorize", Map.of("request", ask, "decision", decision));
    }

    private String code(User u, Map<String, String> ask, String decision) throws Exception {
        Res r = decide(jwt(u), ask, decision);
        assertThat(r.status()).as(r.body().toString()).isEqualTo(200);
        var q = UriComponentsBuilder.fromUri(URI.create(r.str("/redirectTo"))).build().getQueryParams();
        assertThat(r.str("/redirectTo")).startsWith(ask.get("redirect_uri") + "?");
        assertThat(q.getFirst("state")).isEqualTo("a+b%26c");
        return q.getFirst("code");
    }

    private Res form(String path, String... kv) throws Exception {
        var b = post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED);
        for (int i = 0; i < kv.length; i += 2) b.param(kv[i], kv[i + 1]);
        MockHttpServletResponse res = mvc.perform(b).andReturn().getResponse();
        String text = res.getContentAsString();
        JsonNode node = text.isBlank() ? json.createObjectNode() : json.readTree(text);
        return new Res(res.getStatus(), node, null);
    }

    private Res exchange(String client, String code, String verifier) throws Exception {
        return form("/v1/oauth/token", "grant_type", "authorization_code", "code", code, "client_id", client,
                "redirect_uri", CLAUDE, "code_verifier", verifier, "resource", MCP);
    }

    private Res refresh(String client, String token) throws Exception {
        return form("/v1/oauth/token", "grant_type", "refresh_token", "refresh_token", token, "client_id", client);
    }

    private Res mcp(String token, String method, Object params) throws Exception {
        return call("Bearer " + token, "POST", "/v1/mcp", Map.of("jsonrpc", "2.0", "id", 1, "method", method, "params", params));
    }

    private int ping(String token) throws Exception {
        return mcp(token, "ping", Map.of()).status();
    }

    @Test
    void aClientDiscoversTheSignInFromThe401() throws Exception {
        Res r = call(null, "POST", "/v1/mcp", Map.of());
        assertThat(r.status()).isEqualTo(401);
        String doc = "/.well-known/oauth-protected-resource/api/v1/mcp";
        assertThat(r.raw().getResponse().getHeader("WWW-Authenticate")).contains("resource_metadata=\"" + SITE + doc + "\"");
        assertThat(call("Bearer okat_wrong", "POST", "/v1/mcp", Map.of()).raw().getResponse().getHeader("WWW-Authenticate")).contains("invalid_token", doc);
        assertThat(call(null, "GET", "/v1/me", null).raw().getResponse().getHeader("WWW-Authenticate")).isNull();

        Res resource = call(null, "GET", doc, null);
        assertThat(resource.str("/resource")).isEqualTo(MCP);
        assertThat(resource.str("/authorization_servers/0")).isEqualTo(SITE);
        Res server = call(null, "GET", "/.well-known/oauth-authorization-server", null);
        assertThat(server.str("/issuer")).isEqualTo(SITE);
        assertThat(server.str("/code_challenge_methods_supported/0")).isEqualTo("S256");
        assertThat(server.str("/token_endpoint_auth_methods_supported/0")).isEqualTo("none");
        assertThat(server.body().at("/client_id_metadata_document_supported").asBoolean()).isTrue();
        assertThat(call(null, "GET", "/.well-known/openid-configuration", null).status()).isEqualTo(404);
    }

    @Test
    void anApprovedAppWorksAsTheUserUntilDisconnected() throws Exception {
        User u = user("oa");
        String project = project(jwt(u), "OAuth");
        String client = register(CLAUDE);
        Map<String, String> ask = ask(client, CLAUDE);
        Res t = exchange(client, code(u, ask, "write"), VERIFIER);
        assertThat(t.status()).as(t.body().toString()).isEqualTo(200);
        assertThat(t.str("/token_type")).isEqualTo("Bearer");
        assertThat(t.str("/scope")).isEqualTo("read write");
        String access = t.str("/access_token");

        Res created = mcp(access, "tools/call", Map.of("name", "createTask", "arguments", Map.of("projectId", project, "title", "from Claude")));
        assertThat(created.body().at("/result/isError").asBoolean()).as(created.body().toString()).isFalse();
        Res log = call(jwt(u), "GET", "/v1/projects/" + project + "/activity?event=task.created", null);
        assertThat(log.str("/data/0/actor/type")).isEqualTo("OAUTH_APP");
        assertThat(log.str("/data/0/actor/agent")).isEqualTo("Claude");
        assertThat(log.str("/data/0/actor/username")).isEqualTo(u.getUsername());

        // The account itself and destructive administration stay out of reach.
        String tools = mcp(access, "tools/list", Map.of()).body().toString();
        assertThat(tools).contains("\"createTask\"").doesNotContain("\"changePassword\"", "\"createApiKey\"", "\"deleteProject\"");
        Res password = mcp(access, "tools/call", Map.of("name", "changePassword", "arguments", Map.of("newPassword", "hijacked-123")));
        assertThat(password.body().at("/result/isError").asBoolean()).isTrue();
        assertThat(password.body().toString()).contains("insufficient_scope");
        assertThat(call("Bearer " + access, "GET", "/v1/me", null).status()).isEqualTo(403); // issued for the MCP server
        assertThat(call("Bearer " + access, "GET", "/auth/me", null).status()).isEqualTo(401); // internal API

        Res grants = call(jwt(u), "GET", "/v1/oauth/grants", null);
        assertThat(grants.str("/data/0/appName")).isEqualTo("Claude");
        assertThat(call(jwt(u), "DELETE", "/v1/oauth/grants/" + grants.str("/data/0/id"), null).status()).isEqualTo(204);
        assertThat(ping(access)).isEqualTo(401);
        assertThat(refresh(client, t.str("/refresh_token")).str("/error")).isEqualTo("invalid_grant");
    }

    @Test
    void readOnlyAccessCannotWrite() throws Exception {
        User u = user("ro");
        String client = register(CLAUDE);
        Res t = exchange(client, code(u, ask(client, CLAUDE), "read"), VERIFIER);
        assertThat(t.str("/scope")).isEqualTo("read");
        Res w = mcp(t.str("/access_token"), "tools/call", Map.of("name", "createWorkGroup", "arguments", Map.of("name", "x")));
        assertThat(w.body().toString()).contains("insufficient_scope");

        // An app that only asked to read cannot be handed more by a tampered request.
        Map<String, String> ask = ask(client, CLAUDE);
        ask.put("scope", "read");
        assertThat(exchange(client, code(u, ask, "write"), VERIFIER).str("/scope")).isEqualTo("read");
    }

    @Test
    void codesAreBoundToTheClientAndWorkOnce() throws Exception {
        User u = user("cd");
        String client = register(CLAUDE);
        String code = code(u, ask(client, CLAUDE), "write");
        assertThat(exchange(client, code, "w".repeat(43)).str("/error")).isEqualTo("invalid_grant");
        assertThat(exchange(register(CLAUDE), code, VERIFIER).str("/error")).isEqualTo("invalid_grant");
        Res t = exchange(client, code, VERIFIER);
        assertThat(ping(t.str("/access_token"))).isEqualTo(200);
        assertThat(exchange(client, code, VERIFIER).str("/error")).isEqualTo("invalid_grant");
        assertThat(ping(t.str("/access_token"))).isEqualTo(401); // a replayed code ends the connection
    }

    @Test
    void refreshTokensRotateAndAReplayEndsTheConnection() throws Exception {
        User u = user("rf");
        String client = register(CLAUDE);
        Res first = exchange(client, code(u, ask(client, CLAUDE), "write"), VERIFIER);
        String old = first.str("/refresh_token");
        assertThat(ping(old)).isEqualTo(401); // not an access token
        Res second = refresh(client, old);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.str("/refresh_token")).isNotEqualTo(old);
        assertThat(refresh(client, old).status()).isEqualTo(200); // a lost response may be retried at once

        OAuthToken row = tokens.findByTokenHash(Hashing.sha256(old)).orElseThrow();
        row.usedAt = Instant.now().minusSeconds(120);
        tokens.save(row);
        assertThat(refresh(client, old).str("/error")).isEqualTo("invalid_grant");
        assertThat(ping(second.str("/access_token"))).isEqualTo(401);
    }

    @Test
    void expiredTokensStopWorkingAndRevokeEndsTheConnection() throws Exception {
        User u = user("ex");
        String client = register(CLAUDE);
        Res t = exchange(client, code(u, ask(client, CLAUDE), "write"), VERIFIER);
        OAuthToken row = tokens.findByTokenHash(Hashing.sha256(t.str("/access_token"))).orElseThrow();
        row.expiresAt = Instant.now().minusSeconds(1);
        tokens.save(row);
        assertThat(ping(t.str("/access_token"))).isEqualTo(401);
        Res again = refresh(client, t.str("/refresh_token"));
        assertThat(ping(again.str("/access_token"))).isEqualTo(200);
        assertThat(form("/v1/oauth/revoke", "token", again.str("/refresh_token"), "client_id", client).status()).isEqualTo(200);
        assertThat(ping(again.str("/access_token"))).isEqualTo(401);
    }

    @Test
    void badRequestsAreRefusedWithoutRedirecting() throws Exception {
        User u = user("bd");
        String client = register(CLAUDE);
        for (var bad : List.of(Map.entry("redirect_uri", "https://evil.example/cb"), Map.entry("client_id", "okc_unknown"),
                Map.entry("code_challenge_method", "plain"), Map.entry("response_type", "token"), Map.entry("resource", "https://other.example/mcp"))) {
            Map<String, String> ask = ask(client, CLAUDE);
            ask.put(bad.getKey(), bad.getValue());
            Res r = decide(jwt(u), ask, "write");
            assertThat(r.status()).as(bad.toString()).isEqualTo(400);
            assertThat(r.body().has("redirectTo")).isFalse();
        }
        assertThat(decide(jwt(u), ask(client, CLAUDE), "deny").str("/redirectTo")).contains("error=access_denied");
        // Only a person can approve: not a key, not another app, not an anonymous caller.
        assertThat(decide(key(u, "write", "keys:manage"), ask(client, CLAUDE), "write").status()).isEqualTo(403);
        assertThat(decide(null, ask(client, CLAUDE), "write").status()).isEqualTo(401);
        for (String uri : List.of("http://evil.example/cb", "javascript:alert(1)", "https://a.example/#x")) {
            assertThat(call(null, "POST", "/v1/oauth/register", Map.of("redirect_uris", List.of(uri))).status()).as(uri).isEqualTo(400);
        }
    }

    @Test
    void clientMetadataDocumentsAndLoopbackPorts() throws Exception {
        String id = "https://claude.ai/oauth/claude-code-client-metadata";
        OAuthClients clients = new OAuthClients(null, json) {
            @Override
            protected byte[] fetch(String url) {
                return ("{\"client_id\":\"" + id + "\",\"client_name\":\"Claude Code\",\"redirect_uris\":[\"http://localhost/callback\",\"http://127.0.0.1/callback\"]}").getBytes();
            }
        };
        OAuthClients.Client c = clients.find(id);
        assertThat(c.name()).isEqualTo("Claude Code");
        assertThat(c.verifiedHost()).isEqualTo("claude.ai");
        assertThat(OAuthClients.redirectAllowed(c, "http://localhost:3118/callback")).isTrue();
        assertThat(OAuthClients.redirectAllowed(c, "http://127.0.0.1:9/callback")).isTrue();
        assertThat(OAuthClients.redirectAllowed(c, "http://localhost:3118/other")).isFalse();
        assertThat(OAuthClients.redirectAllowed(c, "http://localhost.evil.example/callback")).isFalse();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> clients.find("https://evil.example/copy")).hasMessageContaining("does not match");
    }

    @Test
    void housekeepingKeepsLiveConnections() throws Exception {
        User u = user("hk");
        String client = register(CLAUDE);
        Res t = exchange(client, code(u, ask(client, CLAUDE), "write"), VERIFIER);
        oauth.purge(Instant.now());
        assertThat(ping(t.str("/access_token"))).isEqualTo(200);
        oauth.revokeAll(u.getId());
        assertThat(ping(t.str("/access_token"))).isEqualTo(401);
    }
}
