package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.model.auth.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.stomp.StompSession;

import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class PersonalSpaceTest extends RealtimeTestSupport {

    User ana;
    String web, key, alpha, beta;

    @BeforeEach
    void setUp() throws Exception {
        ana = user("ana");
        web = jwt(ana);
        key = key(ana, "write", "admin");
        beta = project(key, "Beta");
        alpha = project(key, "alpha");
    }

    private static String topic(User user) {
        return "/topic/users/" + user.getId() + "/personal-space";
    }

    private static long id(String prefixed) {
        return Long.parseLong(prefixed.substring(prefixed.indexOf('_') + 1));
    }

    private JsonNode space(String auth) throws Exception {
        Res r = call(auth, "GET", "/personal-space", null);
        assertThat(r.status()).isEqualTo(200);
        return r.body();
    }

    private long task(String project, String title) throws Exception {
        Res r = call(key, "POST", "/v1/projects/" + project + "/tasks", Map.of("title", title));
        assertThat(r.status()).isEqualTo(201);
        return id(r.str("/id"));
    }

    @Test
    void gathersOnlyTheUsersOwnActiveProjects() throws Exception {
        User eve = user("eve");
        String eves = project(key(eve, "write", "admin"), "Secret");
        long inAlpha = task(alpha, "a"), inBeta = task(beta, "b");
        String archived = project(key, "Old");
        task(archived, "old");
        assertThat(call(key, "POST", "/v1/projects/" + archived + "/archive", null).status()).isEqualTo(200);

        JsonNode space = space(web);
        assertThat(space.at("/projects").findValuesAsText("workGroupName")).containsExactly("alpha group", "Beta group");
        assertThat(space.at("/projects/0/columns")).hasSize(3);
        assertThat(space.at("/projects/0/members/0/userId").asLong()).isEqualTo(space.get("userId").asLong()).isEqualTo(ana.getId());
        assertThat(space.get("tasks")).extracting(t -> t.get("id").asLong()).containsExactlyInAnyOrder(inAlpha, inBeta);
        assertThat(space.get("tasks").get(0).get("projectId").asLong()).isIn(id(alpha), id(beta));
        assertThat(space.get("layout").isNull()).isTrue();

        assertThat(space(jwt(eve)).get("projects")).extracting(p -> p.get("id").asLong()).containsExactly(id(eves));
        assertThat(space(jwt(user("new"))).get("projects")).isEmpty();
        assertThat(call(null, "GET", "/personal-space", null).status()).isEqualTo(401);
    }

    @Test
    void detailsHaveLabelsChecklistsAndFinishedColumns() throws Exception {
        long t = task(alpha, "a");
        task(alpha, "plain");
        String api = "/v1/projects/" + alpha;
        String label = call(key, "POST", api + "/labels", Map.of("name", "Goal", "color", "#112233")).str("/id");
        assertThat(call(key, "PATCH", api + "/tasks/tsk_" + t, Map.of("labelIds", List.of(label))).status()).isEqualTo(200);
        call(key, "POST", api + "/tasks/tsk_" + t + "/checklist", Map.of("text", "one", "done", true));
        call(key, "POST", api + "/tasks/tsk_" + t + "/checklist", Map.of("text", "two"));

        JsonNode d = call(web, "GET", "/personal-space/details", null).body();
        assertThat(d.get("tasks")).hasSize(1);
        assertThat(d.at("/tasks/0/id").asLong()).isEqualTo(t);
        assertThat(d.at("/tasks/0/labelIds/0").asLong()).isEqualTo(id(label)).isEqualTo(d.at("/labels/0/id").asLong());
        assertThat(d.at("/tasks/0/checklist/total").asInt()).isEqualTo(2);
        assertThat(d.at("/tasks/0/checklist/done").asInt()).isEqualTo(1);
        JsonNode projects = space(web).get("projects");
        assertThat(d.get("doneColumnIds")).extracting(JsonNode::asLong)
                .containsExactly(projects.at("/0/columns/2/id").asLong(), projects.at("/1/columns/2/id").asLong());
    }

    @Test
    void layoutIsKeptPerUserWithoutForeignOrRepeatedColumns() throws Exception {
        User eve = user("eve");
        project(key(eve, "write", "admin"), "Secret");
        long foreign = space(jwt(eve)).at("/projects/0/columns/0/id").asLong();
        JsonNode projects = space(web).get("projects");
        long a = projects.at("/0/columns/0/id").asLong(), b = projects.at("/1/columns/1/id").asLong();
        BlockingQueue<JsonNode> otherTab = listen(connect(web), topic(ana)), thirdTab = listen(connect(web), topic(ana));

        Map<String, Object> layout = Map.of(
                "lanes", List.of(Map.of("name", " Now ", "columnIds", List.of(a, foreign, b, a)), Map.of("columnIds", List.of(b))),
                "hidden", List.of(a));
        assertThat(call(web, "POST", "/personal-space/layout", layout).status()).isEqualTo(204);

        JsonNode saved = space(web).get("layout");
        assertThat(saved.at("/lanes/0/name").asText()).isEqualTo("Now");
        assertThat(saved.at("/lanes/0/columnIds")).extracting(JsonNode::asLong).containsExactly(a, b);
        assertThat(saved.at("/lanes/1/columnIds")).isEmpty();
        assertThat(saved.get("hidden")).isEmpty();
        assertThat(space(jwt(eve)).get("layout").isNull()).isTrue();
        JsonNode live = next(otherTab);
        assertThat(live.get("type").asText()).isEqualTo("LAYOUT");
        assertThat(live.get("layout")).isEqualTo(saved);
        assertThat(next(thirdTab)).isEqualTo(live);

        assertThat(call(web, "POST", "/personal-space/layout", Map.of("lanes", List.of(), "hidden", List.of())).status()).isEqualTo(400);
        assertThat(call(web, "DELETE", "/personal-space/layout", null).status()).isEqualTo(204);
        assertThat(space(web).get("layout").isNull()).isTrue();
        assertThat(next(otherTab).get("layout").isNull()).isTrue();
    }

    @Test
    void movingATaskReachesTheProjectsOwnBoard() throws Exception {
        long t = task(alpha, "a");
        long done = space(web).at("/projects/0/columns/2/id").asLong();
        StompSession session = connect(web), otherTab = connect(web);
        BlockingQueue<String> errors = listen(session, "/user/queue/errors", String.class);
        BlockingQueue<String> otherErrors = listen(otherTab, "/user/queue/errors", String.class);
        BlockingQueue<JsonNode> board = listen(session, "/topic/projects/" + id(alpha) + "/tasks");

        session.send("/app/board", Map.of("type", "Task",
                "data", Map.of("action", "MOVE", "projectId", id(alpha), "taskId", t, "columnId", done)));
        assertThat(next(board).get("columnId").asLong()).isEqualTo(done);
        assertThat(space(web).at("/tasks/0/columnId").asLong()).isEqualTo(done);

        // A column of another project is refused, and the task stays where it was.
        long other = space(web).at("/projects/1/columns/0/id").asLong();
        session.send("/app/board", Map.of("type", "Task",
                "data", Map.of("action", "MOVE", "projectId", id(alpha), "taskId", t, "columnId", other)));
        assertThat(errors.poll(5, TimeUnit.SECONDS)).as("told to the tab that tried").isNotBlank();
        assertThat(otherErrors.poll(300, TimeUnit.MILLISECONDS)).isNull();
        assertThat(board).isEmpty();
        assertThat(space(web).at("/tasks/0/columnId").asLong()).isEqualTo(done);
    }

    @Test
    void peopleAreToldWhenTheirProjectsChange() throws Exception {
        User ben = user("ben");
        String benWeb = jwt(ben);
        BlockingQueue<JsonNode> anas = listen(connect(web), topic(ana)), bens = listen(connect(benWeb), topic(ben));
        String group = call(key, "GET", "/v1/projects/" + alpha, null).str("/workGroupId");

        // Ben joins the group, then sees its projects.
        assertThat(call(web, "POST", "/join", Map.of("workGroupId", id(group), "username", ben.getUsername())).status()).isLessThan(300);
        drain(anas);
        drain(bens);
        assertThat(call(benWeb, "PATCH", "/join/accept/" + id(group), Map.of()).status()).isLessThan(300);
        assertThat(next(bens).get("type").asText()).isEqualTo("PROJECTS");
        assertThat(next(anas).get("type").asText()).isEqualTo("PROJECTS");
        assertThat(space(benWeb).get("projects")).hasSize(1);
        drain(bens);

        call(web, "PATCH", "/projects/" + id(alpha), Map.of("name", "Renamed"));
        next(bens);
        assertThat(space(benWeb).at("/projects/0/name").asText()).isEqualTo("Renamed");
        drain(bens);

        // Someone who was removed is no longer in the group, but still has to know.
        assertThat(call(web, "DELETE", "/workgroups/" + id(group) + "/members/" + ben.getId(), null).status()).isLessThan(300);
        next(bens);
        assertThat(space(benWeb).get("projects")).isEmpty();
        drain(bens);

        call(web, "PATCH", "/projects/" + id(alpha), Map.of("name", "Again"));
        assertThat(bens.poll(500, TimeUnit.MILLISECONDS)).as("not Ben's project any more").isNull();
    }

    private static void drain(BlockingQueue<JsonNode> queue) throws Exception {
        while (queue.poll(300, TimeUnit.MILLISECONDS) != null) { /* keep emptying */ }
    }
}
