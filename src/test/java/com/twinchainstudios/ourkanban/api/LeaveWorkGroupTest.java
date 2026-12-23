package com.twinchainstudios.ourkanban.api;

import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LeaveWorkGroupTest extends ApiTestSupport {

    @Autowired WorkGroupRepository groups;

    private long group(String web) throws Exception {
        return call(web, "POST", "/workgroups", Map.of("name", "Solo")).body().get("id").asLong();
    }

    @Test
    void theOnlyMemberCannotLeaveUntilTheProjectsAreDeleted() throws Exception {
        User nora = user("nora");
        String web = jwt(nora);
        long group = group(web);
        long project = call(web, "POST", "/workgroups/" + group + "/projects", Map.of("name", "Active")).body().get("id").asLong();

        Res refused = call(web, "DELETE", "/workgroups/" + group + "/leave", null);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.str("/error")).contains("still has projects");
        assertThat(call(key(nora, "write"), "POST", "/v1/workgroups/wg_" + group + "/leave", null).status()).isEqualTo(409);
        assertThat(call(web, "GET", "/projects/" + project + "/columns", null).status()).isEqualTo(200);
        assertThat(call(web, "GET", "/workgroups/mine", null).body()).hasSize(1);

        assertThat(call(web, "DELETE", "/projects/" + project, null).status()).isLessThan(300);
        assertThat(call(web, "DELETE", "/workgroups/" + group + "/leave", null).status()).isEqualTo(204);
        assertThat(call(web, "GET", "/workgroups/mine", null).body()).isEmpty();
        assertThat(groups.existsById(group)).isFalse();
    }

    @Test
    void theOnlyMemberCanLeaveAGroupThatInvitedPeople() throws Exception {
        User otto = user("otto");
        User guest = user("guest");
        String web = jwt(otto);
        long group = group(web);
        Res invited = call(key(otto, "write"), "POST", "/v1/workgroups/wg_" + group + "/invitations",
                Map.of("invitees", List.of(guest.getUsername()), "message", "Join us"));
        assertThat(invited.status()).as(invited.body().toString()).isEqualTo(201);

        assertThat(call(web, "DELETE", "/workgroups/" + group + "/leave", null).status()).isEqualTo(204);
        assertThat(groups.existsById(group)).isFalse();
    }
}
