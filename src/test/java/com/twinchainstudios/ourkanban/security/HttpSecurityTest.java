package com.twinchainstudios.ourkanban.security;

import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.service.auth.JwtService;
import com.twinchainstudios.ourkanban.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** End-to-end checks of SecurityConfig through the real filter chain. */
@AutoConfigureMockMvc
class HttpSecurityTest extends IntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    @Test
    void protectedAuthEndpointsNeedAToken() throws Exception {
        mvc.perform(get("/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/auth/password").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/auth/me").header("Authorization", "Bearer forged.token.here"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginEndpointIsPublic() throws Exception {
        // Wrong credentials, but it reaches the controller instead of the 401 entry point's empty body.
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usernameOrEmail\":\"nobody\",\"password\":\"x\"}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void validTokenReachesProtectedEndpoints() throws Exception {
        User alice = createUser("alice");
        mvc.perform(get("/auth/me").header("Authorization", bearer(alice))).andExpect(status().isOk());
    }

    @Test
    void nonMemberGetsNotFoundOnAnotherProject() throws Exception {
        User alice = createUser("alice");
        User mallory = createUser("mallory");
        Long project = createProject(alice, "Kanban");

        // A non-member gets 404, the same as for a project that does not exist, so project
        // ids cannot be probed (matches the public API). See ProjectService.
        mvc.perform(get("/projects/" + project + "/columns").header("Authorization", bearer(alice)))
                .andExpect(status().isOk());
        mvc.perform(get("/projects/" + project + "/columns").header("Authorization", bearer(mallory)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/projects/" + project + "/calendar").header("Authorization", bearer(mallory)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/projects/" + project + "/blackboard").header("Authorization", bearer(mallory)))
                .andExpect(status().isNotFound());
    }
}
