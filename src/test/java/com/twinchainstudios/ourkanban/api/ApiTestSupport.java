package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.twinchainstudios.ourkanban.model.auth.AuthProvider;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.service.auth.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Base for public API tests. Unlike IntegrationTest these are not wrapped in a test
 * transaction: every call commits like a real request, so after-commit hooks, dry runs
 * and lazy loading behave as in production. Usernames are unique per test.
 */
@SpringBootTest
@AutoConfigureMockMvc
abstract class ApiTestSupport {

    @Autowired protected MockMvc mvc;
    @Autowired protected JwtService jwtService;
    @Autowired protected UserRepository users;
    @Autowired protected ObjectMapper json;

    protected record Res(int status, JsonNode body, MvcResult raw) {
        String str(String pointer) { return body.at(pointer).asText(null); }
    }

    protected User user(String name) {
        User u = new User();
        String unique = name + UUID.randomUUID().toString().substring(0, 8);
        u.setUsername(unique);
        u.setEmail(unique + "@example.test");
        u.setPassword("{noop}unused");
        u.setProvider(AuthProvider.LOCAL);
        u.setEmailVerified(true);
        return users.save(u);
    }

    protected String jwt(User u) {
        return "Bearer " + jwtService.generateToken(u);
    }

    protected String key(User u, String... scopes) throws Exception {
        Res r = call(jwt(u), "POST", "/v1/api-keys", java.util.Map.of("name", "test", "scopes", java.util.List.of(scopes)));
        if (r.status != 201) throw new AssertionError("key creation failed: " + r.body);
        return "Bearer " + r.str("/secret");
    }

    protected Res call(String auth, String method, String path, Object body, String... headers) throws Exception {
        MockHttpServletRequestBuilder b = request(org.springframework.http.HttpMethod.valueOf(method), path);
        if (auth != null) b.header("Authorization", auth);
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(body instanceof String s ? s : json.writeValueAsString(body));
        MvcResult res = mvc.perform(b).andReturn();
        String text = res.getResponse().getContentAsString();
        JsonNode node = text.isBlank() ? json.createObjectNode() : json.readTree(text);
        return new Res(res.getResponse().getStatus(), node, res);
    }

    /** Creates a group and a project with columns To do / Doing / Done; returns the project id. */
    protected String project(String auth, String name) throws Exception {
        Res g = call(auth, "POST", "/v1/workgroups", java.util.Map.of("name", name + " group"));
        if (g.status != 201) throw new AssertionError(g.body.toString());
        Res p = call(auth, "POST", "/v1/workgroups/" + g.str("/id") + "/projects", java.util.Map.of("name", name));
        if (p.status != 201) throw new AssertionError(p.body.toString());
        return p.str("/id");
    }
}
