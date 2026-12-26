package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.model.auth.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.stomp.StompSession;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;

import static org.assertj.core.api.Assertions.assertThat;

/** Drawers through the public API, the web app's endpoints and the live topics. */
class DrawersTest extends RealtimeTestSupport {

    User ana;
    String auth, project, base, web;

    @BeforeEach
    void setUp() throws Exception {
        ana = user("ana");
        auth = jwt(ana);
        project = project(auth, "Drawers");
        base = "/v1/projects/" + project;
        web = "/projects/" + raw(project) + "/drawers";
    }

    private static long raw(String id) {
        return Long.parseLong(id.substring(id.indexOf('_') + 1));
    }

    private String drawer(String name) throws Exception {
        Res r = call(auth, "POST", base + "/drawers", Map.of("name", name));
        assertThat(r.status()).isEqualTo(201);
        return r.str("/id");
    }

    private String task(String title, String drawerId) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("title", title));
        if (drawerId != null) body.put("drawerId", drawerId);
        Res r = call(auth, "POST", base + "/tasks", body);
        assertThat(r.status()).isEqualTo(201);
        return r.str("/id");
    }

    private List<String> texts(JsonNode list, String field) {
        return list.findValuesAsText(field);
    }

    @Test
    void drawersAreCreatedEditedAndOrdered() throws Exception {
        String one = drawer("Sprint 1");
        String two = drawer("Sprint 2");

        Res edited = call(auth, "PATCH", base + "/drawers/" + one, Map.of("startDate", "2027-01-04", "endDate", "2027-01-17"));
        assertThat(edited.status()).isEqualTo(200);
        assertThat(edited.str("/name")).isEqualTo("Sprint 1");
        assertThat(edited.str("/endDate")).isEqualTo("2027-01-17");
        assertThat(edited.body().at("/version").asInt()).isEqualTo(1);

        assertThat(call(auth, "PATCH", base + "/drawers/" + one, Map.of("name", "Old"), "If-Match", "0").status()).isEqualTo(412);
        assertThat(call(auth, "PATCH", base + "/drawers/" + one, Map.of("endDate", "2027-01-01")).status()).isEqualTo(422);
        assertThat(call(auth, "POST", base + "/drawers", Map.of("name", " ")).status()).isEqualTo(422);
        assertThat(call(auth, "POST", base + "/drawers", Map.of("name", "x".repeat(81))).status()).isEqualTo(422);

        assertThat(call(auth, "PUT", base + "/drawers/order", Map.of("drawerIds", List.of(two))).status()).isEqualTo(422);
        Res ordered = call(auth, "PUT", base + "/drawers/order", Map.of("drawerIds", List.of(two, one)));
        assertThat(texts(ordered.body().at("/data"), "id")).containsExactly(two, one);
        assertThat(texts(call(auth, "GET", base + "/drawers", null).body().at("/data"), "id")).containsExactly(two, one);
    }

    @Test
    void tasksGoInAndOutWithoutLeavingTheirColumn() throws Exception {
        String sprint = drawer("Sprint 1");
        String in = task("In", sprint);
        String out = task("Out", null);
        String column = call(auth, "GET", base + "/tasks/" + out, null).str("/columnId");

        assertThat(texts(call(auth, "GET", base + "/tasks?drawerId=" + sprint, null).body().at("/data"), "id")).containsExactly(in);
        assertThat(texts(call(auth, "GET", base + "/tasks?drawerId=none", null).body().at("/data"), "id")).containsExactly(out);

        Res moved = call(auth, "PATCH", base + "/tasks/" + out, Map.of("drawerId", sprint));
        assertThat(moved.str("/drawerId")).isEqualTo(sprint);
        assertThat(moved.str("/columnId")).isEqualTo(column);
        assertThat(call(auth, "GET", base + "/drawers/" + sprint, null).body().at("/taskCount").asInt()).isEqualTo(2);

        Res snapshot = call(auth, "GET", base + "/snapshot", null);
        assertThat(snapshot.str("/drawers/0/id")).isEqualTo(sprint);
        assertThat(snapshot.str("/columns/0/tasks/0/drawerId")).isEqualTo(sprint);

        assertThat(call(auth, "PATCH", base + "/tasks/" + in, "{\"drawerId\":null}").body().at("/drawerId").isNull()).isTrue();

        String elsewhere = project(auth, "Elsewhere");
        String foreign = call(auth, "POST", "/v1/projects/" + elsewhere + "/drawers", Map.of("name", "Foreign")).str("/id");
        assertThat(call(auth, "PATCH", base + "/tasks/" + in, Map.of("drawerId", foreign)).status()).isEqualTo(422);
        assertThat(call(auth, "GET", base + "/drawers/" + foreign, null).status()).isEqualTo(404);
    }

    @Test
    void deletingADrawerKeepsItsTasks() throws Exception {
        String sprint = drawer("Sprint 1");
        String task = task("Survivor", sprint);

        Res preview = call(auth, "DELETE", base + "/drawers/" + sprint + "?dryRun=true", null);
        assertThat(preview.body().at("/wouldDelete/tasksReleased").asInt()).isEqualTo(1);
        assertThat(call(auth, "GET", base + "/tasks/" + task, null).str("/drawerId")).isEqualTo(sprint);

        // Deleted while its drawer was there, and restored once it is not.
        String trashed = task("Trashed", sprint);
        assertThat(call(auth, "DELETE", base + "/tasks/" + trashed, null).status()).isEqualTo(204);

        assertThat(call(auth, "DELETE", base + "/drawers/" + sprint, null).status()).isEqualTo(204);
        Res kept = call(auth, "GET", base + "/tasks/" + task, null);
        assertThat(kept.status()).isEqualTo(200);
        assertThat(kept.body().at("/drawerId").isNull()).isTrue();
        assertThat(call(auth, "GET", base + "/drawers", null).body().at("/data")).isEmpty();

        Res restored = call(auth, "POST", base + "/tasks/" + trashed + "/restore", null);
        assertThat(restored.status()).isEqualTo(201);
        assertThat(restored.body().at("/drawerId").isNull()).isTrue();
    }

    @Test
    void aProjectWithDrawersCanBeDeletedAndDuplicated() throws Exception {
        String sprint = drawer("Sprint 1");
        call(auth, "PATCH", base + "/drawers/" + sprint, Map.of("startDate", "2027-01-04"));
        task("In", sprint);
        task("Out", null);

        Res job = call(auth, "POST", base + "/duplicate", Map.of("name", "Copy"));
        assertThat(job.status()).isEqualTo(202);
        String copy = null;
        for (int i = 0; i < 50 && copy == null; i++) {
            Thread.sleep(100);
            copy = call(auth, "GET", "/v1/jobs/" + job.str("/id"), null).str("/result/projectId");
        }
        assertThat(copy).isNotNull();
        JsonNode copied = call(auth, "GET", "/v1/projects/" + copy + "/drawers", null).body().at("/data/0");
        assertThat(copied.at("/name").asText()).isEqualTo("Sprint 1");
        assertThat(copied.at("/startDate").asText()).isEqualTo("2027-01-04");
        assertThat(copied.at("/taskCount").asInt()).isEqualTo(1);
        assertThat(copied.at("/id").asText()).isNotEqualTo(sprint);

        assertThat(call(auth, "DELETE", base, null).status()).isEqualTo(204);
        assertThat(call(auth, "DELETE", "/projects/" + raw(copy), null).status()).isLessThan(300);
        assertThat(call(auth, "GET", "/v1/projects/" + copy, null).status()).isEqualTo(404);
    }

    @Test
    void theWebAppManagesDrawersAndEveryoneSeesItLive() throws Exception {
        long projectId = raw(project);
        StompSession session = connect(auth);
        BlockingQueue<JsonNode> drawers = listen(session, "/topic/projects/" + projectId + "/drawers");
        BlockingQueue<JsonNode> tasks = listen(session, "/topic/projects/" + projectId + "/tasks");

        Res created = call(auth, "POST", web, Map.of("name", "Sprint 1", "startDate", "2027-01-04", "endDate", "2027-01-17"));
        assertThat(created.status()).isEqualTo(200);
        long id = created.body().at("/id").asLong();
        assertThat(next(drawers).at("/0/name").asText()).isEqualTo("Sprint 1");

        String task = task("Live", null);
        assertThat(next(tasks).at("/drawerId").isNull()).isTrue();
        Map<String, Object> message = new HashMap<>(Map.of("action", "DRAWER", "projectId", projectId, "taskId", raw(task), "drawerId", id));
        session.send("/app/board", Map.of("type", "Task", "data", message));
        assertThat(next(tasks).at("/drawerId").asLong()).isEqualTo(id);
        message.put("drawerId", null);
        session.send("/app/board", Map.of("type", "Task", "data", message));
        assertThat(next(tasks).at("/drawerId").isNull()).isTrue();

        assertThat(call(auth, "PUT", web + "/" + id, Map.of("name", "Sprint one")).status()).isEqualTo(200);
        JsonNode renamed = next(drawers).at("/0");
        assertThat(renamed.at("/name").asText()).isEqualTo("Sprint one");
        assertThat(renamed.at("/startDate").isNull()).isTrue();
        assertThat(call(auth, "PUT", web + "/" + id, Map.of("name", "x", "startDate", "2027-01-04", "endDate", "2027-01-01")).status()).isEqualTo(400);

        Res space = call(auth, "GET", "/personal-space", null);
        assertThat(space.str("/projects/0/drawers/0/name")).isEqualTo("Sprint one");

        assertThat(call(auth, "DELETE", web + "/" + id, null).status()).isEqualTo(204);
        assertThat(next(drawers)).isEmpty();

        List<String> events = texts(call(auth, "GET", base + "/activity", null).body().at("/data"), "event");
        assertThat(events).contains("drawer.created", "drawer.updated", "drawer.deleted");
        session.disconnect();
    }

    @Test
    void outsidersCannotTouchDrawers() throws Exception {
        String sprint = drawer("Sprint 1");
        String mallory = jwt(user("mallory"));
        // A non-member gets 404 (not 403) so project ids can't be probed. See ProjectService.
        assertThat(call(mallory, "GET", web, null).status()).isEqualTo(404);
        assertThat(call(mallory, "POST", web, Map.of("name", "Mine")).status()).isEqualTo(404);
        assertThat(call(mallory, "DELETE", web + "/" + raw(sprint), null).status()).isEqualTo(404);
        assertThat(call(mallory, "GET", base + "/drawers", null).status()).isEqualTo(404);

        String reader = key(ana, "tasks:read");
        assertThat(call(reader, "GET", base + "/drawers", null).status()).isEqualTo(200);
        assertThat(call(reader, "POST", base + "/drawers", Map.of("name", "No")).status()).isEqualTo(403);
    }
}
