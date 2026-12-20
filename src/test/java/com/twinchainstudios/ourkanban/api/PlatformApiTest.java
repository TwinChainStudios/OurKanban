package com.twinchainstudios.ourkanban.api;

import com.twinchainstudios.ourkanban.model.auth.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformApiTest extends ApiTestSupport {

    @Test
    void activityIsRecordedAndSearchable() throws Exception {
        User frank = user("frank");
        String key = key(frank, "write", "admin");
        String prj = project(key, "Audit");
        Res t = call(key, "POST", "/v1/projects/" + prj + "/tasks", Map.of("title", "Quarterly report"), "OurKanban-Agent", "test-agent/1.0");
        call(key, "PATCH", "/v1/projects/" + prj + "/tasks/" + t.str("/id"), Map.of("priority", "HIGH"));

        Res act = call(key, "GET", "/v1/projects/" + prj + "/activity?event=task.*", null);
        assertThat(act.status()).as(act.body().toString()).isEqualTo(200);
        assertThat(act.body().get("data").size()).isEqualTo(2);
        assertThat(act.str("/data/0/event")).isEqualTo("task.updated");
        assertThat(act.str("/data/0/changes/priority/to")).isEqualTo("HIGH");
        assertThat(act.str("/data/1/actor/agent")).isEqualTo("test-agent/1.0");
        assertThat(act.str("/data/1/source")).isEqualTo("API");

        Res paged = call(key, "GET", "/v1/projects/" + prj + "/activity?limit=1", null);
        assertThat(paged.body().get("hasMore").asBoolean()).isTrue();
        Res next = call(key, "GET", "/v1/projects/" + prj + "/activity?limit=1&cursor=" + paged.str("/nextCursor"), null);
        assertThat(next.str("/data/0/id")).isNotEqualTo(paged.str("/data/0/id"));

        Res one = call(key, "GET", "/v1/activity/" + act.str("/data/0/id"), null);
        assertThat(one.status()).isEqualTo(200);
        assertThat(call(key(user("gina"), "read"), "GET", "/v1/activity/" + act.str("/data/0/id"), null).status()).isEqualTo(404);

        Res mine = call(key, "GET", "/v1/me/activity?event=project.created", null);
        assertThat(mine.body().get("data").size()).isEqualTo(1);

        Res found = call(key, "GET", "/v1/search?q=quarterly", null);
        assertThat(found.str("/data/0/type")).isEqualTo("task");
    }

    @Test
    void notificationsAndAnnouncements() throws Exception {
        User leader = user("hal");
        String key = key(leader, "write", "admin");
        String prj = project(key, "Team");
        Res a = call(key, "POST", "/v1/projects/" + prj + "/announcements", Map.of("text", "Release on Friday"));
        assertThat(a.status()).as(a.body().toString()).isEqualTo(201);
        assertThat(call(key, "GET", "/v1/projects/" + prj + "/announcements", null).body().get("data").size()).isEqualTo(1);
        Res inbox = call(key, "GET", "/v1/me/notifications?unread=true", null);
        assertThat(inbox.status()).isEqualTo(200);
        assertThat(call(key, "POST", "/v1/me/notifications/mark-all-read", Map.of()).status()).isEqualTo(204);
        assertThat(call(key, "DELETE", "/v1/projects/" + prj + "/announcements/" + a.str("/id"), null).status()).isEqualTo(204);
    }

    @Test
    void webhooksRejectUnsafeUrls() throws Exception {
        String key = key(user("ivy"), "write", "webhooks:manage");
        Res local = call(key, "POST", "/v1/webhooks", Map.of("url", "https://127.0.0.1/hook", "events", List.of("task.*")));
        assertThat(local.status()).isEqualTo(422);
        Res unknown = call(key, "POST", "/v1/webhooks", Map.of("url", "https://10.0.0.5/hook", "events", List.of("nope.*")));
        assertThat(unknown.status()).isEqualTo(422);
        Res types = call(null, "GET", "/v1/webhooks/event-types", null);
        assertThat(types.status()).isEqualTo(200);
    }

    @Test
    void batchRunsInOrderAndRollsBackAtomically() throws Exception {
        String key = key(user("jack"), "write", "admin");
        String prj = project(key, "Batch");
        Res ok = call(key, "POST", "/v1/batch", Map.of("operations", List.of(
                Map.of("id", "a", "method", "POST", "path", "/projects/" + prj + "/tasks", "body", Map.of("title", "first")),
                Map.of("id", "b", "method", "POST", "path", "/projects/" + prj + "/tasks/$ref:a.id/comments", "body", Map.of("body", "on $ref:a.id")))));
        assertThat(ok.status()).as(ok.body().toString()).isEqualTo(200);
        assertThat(ok.body().at("/results/1/status").asInt()).isEqualTo(201);
        assertThat(ok.str("/results/1/body/taskId")).isEqualTo(ok.str("/results/0/body/id"));

        Res atomic = call(key, "POST", "/v1/batch", Map.of("atomic", true, "operations", List.of(
                Map.of("method", "POST", "path", "/projects/" + prj + "/tasks", "body", Map.of("title", "rolled back")),
                Map.of("method", "POST", "path", "/projects/" + prj + "/tasks", "body", Map.of()))));
        assertThat(atomic.body().get("committed").asBoolean()).as(atomic.body().toString()).isFalse();
        Res list = call(key, "GET", "/v1/projects/" + prj + "/tasks", null);
        assertThat(list.body().get("data").size()).isEqualTo(1);
    }

    @Test
    void mcpExposesTheApiAsTools() throws Exception {
        String key = key(user("kim"), "write", "admin");
        String prj = project(key, "Agents");
        Res init = call(key, "POST", "/v1/mcp", Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize",
                "params", Map.of("protocolVersion", "2025-06-18", "capabilities", Map.of(), "clientInfo", Map.of("name", "t", "version", "1"))));
        assertThat(init.str("/result/serverInfo/name")).isEqualTo("ourkanban");
        Res tools = call(key, "POST", "/v1/mcp", Map.of("jsonrpc", "2.0", "id", 2, "method", "tools/list"));
        assertThat(tools.body().at("/result/tools").size()).isGreaterThan(100);
        Res created = call(key, "POST", "/v1/mcp", Map.of("jsonrpc", "2.0", "id", 3, "method", "tools/call",
                "params", Map.of("name", "createTask", "arguments", Map.of("projectId", prj, "title", "from an agent"))));
        assertThat(created.body().at("/result/isError").asBoolean()).as(created.body().toString()).isFalse();
        assertThat(created.str("/result/structuredContent/title")).isEqualTo("from an agent");
        Res act = call(key, "GET", "/v1/projects/" + prj + "/activity?event=task.created", null);
        assertThat(act.str("/data/0/source")).isEqualTo("MCP");

        String readOnly = key(user("lee"), "read");
        Res limited = call(readOnly, "POST", "/v1/mcp", Map.of("jsonrpc", "2.0", "id", 4, "method", "tools/list"));
        assertThat(limited.body().at("/result/tools").size()).isLessThan(tools.body().at("/result/tools").size());
    }
}
