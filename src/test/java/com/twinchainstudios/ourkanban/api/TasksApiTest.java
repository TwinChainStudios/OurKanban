package com.twinchainstudios.ourkanban.api;

import com.twinchainstudios.ourkanban.model.auth.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TasksApiTest extends ApiTestSupport {

    @Test
    void apiKeyCanRunTheBoard() throws Exception {
        User alice = user("alice");
        String key = key(alice, "write", "admin");
        String prj = project(key, "Board");

        Res cols = call(key, "GET", "/v1/projects/" + prj + "/columns", null);
        assertThat(cols.status()).isEqualTo(200);
        String todo = cols.str("/data/0/id");
        String done = cols.str("/data/" + (cols.body().get("data").size() - 1) + "/id");

        Res label = call(key, "POST", "/v1/projects/" + prj + "/labels", Map.of("name", "bug", "color", "#ef4444"));
        assertThat(label.status()).as(label.body().toString()).isEqualTo(201);

        Res t1 = call(key, "POST", "/v1/projects/" + prj + "/tasks",
                Map.of("title", "Fix login", "priority", "HIGH", "labelIds", List.of(label.str("/id")), "checklist", List.of("repro", "fix")));
        assertThat(t1.status()).as(t1.body().toString()).isEqualTo(201);
        assertThat(t1.str("/columnId")).isEqualTo(todo);
        assertThat(t1.body().at("/checklist/total").asInt()).isEqualTo(2);
        String task = t1.str("/id");

        Res byNumber = call(key, "GET", "/v1/projects/" + prj + "/tasks/" + t1.body().get("number").asText(), null);
        assertThat(byNumber.str("/id")).isEqualTo(task);

        Res patched = call(key, "PATCH", "/v1/projects/" + prj + "/tasks/" + task, Map.of("description", "steps"),
                "If-Match", t1.body().get("version").asText());
        assertThat(patched.status()).as(patched.body().toString()).isEqualTo(200);
        Res stale = call(key, "PATCH", "/v1/projects/" + prj + "/tasks/" + task, Map.of("title", "x"), "If-Match", "999");
        assertThat(stale.status()).isEqualTo(412);

        Res moved = call(key, "POST", "/v1/projects/" + prj + "/tasks/" + task + "/move", Map.of("columnId", done));
        assertThat(moved.status()).as(moved.body().toString()).isEqualTo(200);
        assertThat(moved.str("/status")).isEqualTo("DONE");

        Res comment = call(key, "POST", "/v1/projects/" + prj + "/tasks/" + task + "/comments", Map.of("body", "investigating @" + alice.getUsername()));
        assertThat(comment.status()).as(comment.body().toString()).isEqualTo(201);
        assertThat(comment.body().get("mentions").size()).isEqualTo(1);
        Res react = call(key, "PUT", "/v1/projects/" + prj + "/tasks/" + task + "/comments/" + comment.str("/id") + "/reactions/👍", null);
        assertThat(react.status()).isEqualTo(200);

        Res t2 = call(key, "POST", "/v1/projects/" + prj + "/tasks", Map.of("title", "Deploy"));
        Res dep = call(key, "POST", "/v1/projects/" + prj + "/tasks/" + t2.str("/id") + "/dependencies", Map.of("blockedByTaskId", task));
        assertThat(dep.status()).as(dep.body().toString()).isEqualTo(201);
        Res cycle = call(key, "POST", "/v1/projects/" + prj + "/tasks/" + task + "/dependencies", Map.of("blockedByTaskId", t2.str("/id")));
        assertThat(cycle.status()).isEqualTo(409);

        Res open = call(key, "GET", "/v1/projects/" + prj + "/tasks?status=OPEN", null);
        assertThat(open.body().get("data").size()).isEqualTo(1);
        Res search = call(key, "GET", "/v1/projects/" + prj + "/tasks?q=investigating", null);
        assertThat(search.str("/data/0/id")).isEqualTo(task);

        Res dry = call(key, "DELETE", "/v1/projects/" + prj + "/tasks/" + task + "?dryRun=true", null);
        assertThat(dry.status()).isEqualTo(200);
        assertThat(call(key, "GET", "/v1/projects/" + prj + "/tasks/" + task, null).status()).isEqualTo(200);

        assertThat(call(key, "DELETE", "/v1/projects/" + prj + "/tasks/" + task, null).status()).isEqualTo(204);
        assertThat(call(key, "GET", "/v1/projects/" + prj + "/tasks/" + task, null).status()).isEqualTo(404);
        Res trash = call(key, "GET", "/v1/projects/" + prj + "/trash", null);
        assertThat(trash.body().get("data").size()).isEqualTo(1);
        Res restored = call(key, "POST", "/v1/projects/" + prj + "/tasks/" + task + "/restore", null);
        assertThat(restored.status()).as(restored.body().toString()).isEqualTo(201);
        assertThat(restored.str("/restoredFromId")).isEqualTo(task);
        assertThat(restored.body().at("/checklist/total").asInt()).isEqualTo(2);
        assertThat(restored.body().get("commentCount").asInt()).isEqualTo(1);

        Res history = call(key, "GET", "/v1/projects/" + prj + "/tasks/" + task + "/history", null);
        assertThat(history.body().get("data").size()).isGreaterThanOrEqualTo(4);

        Res bulk = call(key, "POST", "/v1/projects/" + prj + "/tasks/bulk",
                Map.of("tasks", List.of(Map.of("title", "a"), Map.of("title", "b"))));
        assertThat(bulk.status()).as(bulk.body().toString()).isEqualTo(201);
        Res bulkUpdate = call(key, "PATCH", "/v1/projects/" + prj + "/tasks/bulk",
                Map.of("ids", List.of(bulk.str("/data/0/id"), bulk.str("/data/1/id")), "patch", Map.of("priority", "LOW")));
        assertThat(bulkUpdate.status()).as(bulkUpdate.body().toString()).isEqualTo(200);
        assertThat(bulkUpdate.str("/data/1/priority")).isEqualTo("LOW");
    }

    @Test
    void scopesAndProblemsAreEnforced() throws Exception {
        User bob = user("bob");
        String admin = key(bob, "write", "admin");
        String prj = project(admin, "Scoped");
        String readOnly = key(bob, "read");

        assertThat(call(readOnly, "GET", "/v1/projects/" + prj + "/tasks", null).status()).isEqualTo(200);
        Res denied = call(readOnly, "POST", "/v1/projects/" + prj + "/tasks", Map.of("title", "nope"));
        assertThat(denied.status()).isEqualTo(403);
        assertThat(denied.raw().getResponse().getContentType()).contains("application/problem+json");

        Res invalid = call(admin, "POST", "/v1/projects/" + prj + "/tasks", Map.of("priority", "HIGH"));
        assertThat(invalid.status()).isEqualTo(422);

        User eve = user("eve");
        assertThat(call(key(eve, "write", "admin"), "GET", "/v1/projects/" + prj, null).status()).isEqualTo(404);

        assertThat(call(admin, "GET", "/v1/nope", null).status()).isEqualTo(404);
        // API keys only work on the public API
        assertThat(call(admin, "GET", "/auth/me", null).status()).isEqualTo(401);
    }

    @Test
    void columnsCanBeManaged() throws Exception {
        String key = key(user("carol"), "write", "admin");
        String prj = project(key, "Cols");
        Res c = call(key, "POST", "/v1/projects/" + prj + "/columns", Map.of("name", "Review", "position", 1, "wipLimit", 3));
        assertThat(c.status()).as(c.body().toString()).isEqualTo(201);
        Res list = call(key, "GET", "/v1/projects/" + prj + "/columns", null);
        assertThat(list.str("/data/1/id")).isEqualTo(c.str("/id"));
        String first = list.str("/data/0/id");
        call(key, "POST", "/v1/projects/" + prj + "/tasks", Map.of("title", "x", "columnId", first));
        Res notEmpty = call(key, "DELETE", "/v1/projects/" + prj + "/columns/" + first, null);
        assertThat(notEmpty.status()).isEqualTo(409);
        Res moved = call(key, "DELETE", "/v1/projects/" + prj + "/columns/" + first + "?moveTasksTo=" + c.str("/id"), null);
        assertThat(moved.status()).as(moved.body().toString()).isEqualTo(204);
        Res after = call(key, "GET", "/v1/projects/" + prj + "/columns", null);
        assertThat(after.str("/data/0/id")).as(after.body().toString() + moved.body()).isEqualTo(c.str("/id"));
        assertThat(after.body().at("/data/0/taskCount").asInt()).isEqualTo(1);
    }
}
