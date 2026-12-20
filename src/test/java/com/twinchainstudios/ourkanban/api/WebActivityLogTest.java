package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskMessage;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.service.domain.websockets.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Actions taken in the web app (legacy REST + WebSocket) land in the same activity log. */
class WebActivityLogTest extends ApiTestSupport {

    @Autowired TaskService taskService;

    @Test
    void webAppActionsAreLogged() throws Exception {
        User mia = user("mia");
        String web = jwt(mia);
        Res g = call(web, "POST", "/workgroups", Map.of("name", "Web group"));
        assertThat(g.status()).as(g.body().toString()).isLessThan(300);
        Res p = call(web, "POST", "/workgroups/" + g.body().get("id").asLong() + "/projects", Map.of("name", "Web project"));
        assertThat(p.status()).as(p.body().toString()).isLessThan(300);
        long projectId = p.body().get("id").asLong();
        Res col = call(web, "POST", "/projects/" + projectId + "/columns", Map.of("name", "QA"));
        assertThat(col.status()).as(col.body().toString()).isLessThan(300);

        TaskMessage create = new TaskMessage();
        create.action = "CREATE";
        create.projectId = projectId;
        create.title = "Made in the browser";
        create.columnId = col.body().get("id").asLong();
        TaskDto dto = taskService.handleMessage(create, new UserPrincipal(users.findById(mia.getId()).orElseThrow()));
        TaskMessage update = new TaskMessage();
        update.action = "UPDATE";
        update.projectId = projectId;
        update.taskId = dto.id;
        update.priority = "HIGH";
        taskService.handleMessage(update, new UserPrincipal(users.findById(mia.getId()).orElseThrow()));

        String key = key(mia, "read");
        Res act = call(key, "GET", "/v1/projects/prj_" + projectId + "/activity", null);
        assertThat(act.status()).as(act.body().toString()).isEqualTo(200);
        List<String> events = new ArrayList<>();
        for (JsonNode e : act.body().get("data")) {
            events.add(e.get("event").asText());
            assertThat(e.get("source").asText()).isEqualTo("WEB");
            assertThat(e.at("/actor/username").asText()).isEqualTo(mia.getUsername());
        }
        assertThat(events).containsExactly("task.updated", "task.created", "column.created", "project.created");
        assertThat(act.str("/data/0/changes/priority/to")).isEqualTo("HIGH");

        Res mine = call(key, "GET", "/v1/me/activity?event=workgroup.*", null);
        assertThat(mine.body().get("data").size()).isEqualTo(1);
    }
}
