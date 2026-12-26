package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.domain.BlackboardRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import com.twinchainstudios.ourkanban.service.domain.WorkGroupService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Several blackboards per project, nesting, and the main board, through the web app and the API. */
class BlackboardsTest extends ApiTestSupport {

    @Autowired BlackboardRepository boards;
    @Autowired WorkGroupRepository groups;
    @Autowired WorkGroupService workGroups;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    User leader;
    String web, key, prj;
    long projectId;

    @BeforeEach
    void setUp() throws Exception {
        leader = user("lea");
        web = jwt(leader);
        key = key(leader, "write", "admin");
        prj = project(key, "Boards");
        projectId = Long.parseLong(prj.substring(4));
    }

    private String api(String path) { return "/v1/projects/" + prj + path; }

    private String site(String path) { return "/projects/" + projectId + path; }

    private Res ok(Res r) {
        assertThat(r.status()).as(r.body().toString()).isBetween(200, 299);
        return r;
    }

    private String create(String name) throws Exception {
        return ok(call(key, "POST", api("/blackboards"), Map.of("name", name))).str("/id");
    }

    private Res nest(String on, String shown, int row, int col) throws Exception {
        return call(key, "POST", api("/blackboards/" + on + "/elements"),
                Map.of("attachmentType", "BLACKBOARD_REFERENCE", "reference", Map.of("type", "BLACKBOARD", "id", shown), "row", row, "col", col));
    }

    private static long num(String id) { return Long.parseLong(id.substring(id.indexOf('_') + 1)); }

    private String mainId() throws Exception { return ok(call(key, "GET", api("/blackboard"), null)).str("/id"); }

    @Test
    void aProjectStartsWithOneMainBoardThatCannotBeDeleted() throws Exception {
        Res list = ok(call(web, "GET", site("/blackboards"), null));
        assertThat(list.body()).hasSize(1);
        assertThat(list.body().at("/0/info/main").asBoolean()).isTrue();
        long id = list.body().at("/0/info/id").asLong();
        assertThat(call(web, "DELETE", site("/blackboards/" + id), null).status()).isEqualTo(409);
        assertThat(call(key, "DELETE", api("/blackboards/bb_" + id), null).status()).isEqualTo(409);

        Res second = ok(call(web, "POST", site("/blackboards"), Map.of()));
        assertThat(second.str("/name")).isEqualTo("Blackboard 2");
        assertThat(second.body().get("main").asBoolean()).isFalse();
        ok(call(web, "POST", site("/blackboards/" + second.body().get("id").asLong() + "/main"), Map.of()));

        // The old one can go now, and the shortcut path follows the new main board.
        ok(call(web, "DELETE", site("/blackboards/" + id), null));
        assertThat(num(mainId())).isEqualTo(second.body().get("id").asLong());
        assertThat(ok(call(web, "GET", site("/blackboards"), null)).body()).hasSize(1);
    }

    @Test
    void aBoardFromBeforeTheFlagExistedIsMainAndKeepsItsContent() throws Exception {
        ok(call(web, "POST", site("/blackboard/elements"), Map.of("row", 0, "col", 0, "width", 1, "height", 1, "attachmentType", "NONE", "textContent", "old note")));
        // What ddl-auto leaves in rows that existed before the new columns.
        jdbc.update("UPDATE blackboards SET main_board = FALSE, name = NULL, created_by_user_id = NULL WHERE project_id = ?", projectId);
        create("Newer");
        Res list = ok(call(web, "GET", site("/blackboards"), null));
        assertThat(list.body().at("/0/info/main").asBoolean()).isTrue();
        assertThat(list.str("/0/info/name")).isEqualTo("Blackboard");
        assertThat(list.str("/0/elements/0/textContent")).isEqualTo("old note");
        assertThat(list.body().at("/1/info/main").asBoolean()).isFalse();
    }

    @Test
    void boardsCanContainEachOtherWithoutRecursingInJson() throws Exception {
        String a = mainId(), b = create("B"), c = create("C");
        ok(nest(a, b, 0, 0));
        ok(nest(b, c, 0, 0));
        ok(nest(c, a, 0, 0)); // cycle a > b > c > a
        ok(nest(b, a, 1, 0)); // and a direct one
        assertThat(nest(a, a, 1, 1).status()).isEqualTo(422);
        assertThat(call(web, "POST", site("/blackboards/" + num(a) + "/elements"),
                Map.of("width", 1, "height", 1, "attachmentType", "BLACKBOARD_REFERENCE", "linkedBlackboardId", num(a))).status()).isEqualTo(409);

        Res board = ok(call(key, "GET", api("/blackboards/" + b), null));
        assertThat(board.body().get("childBlackboardIds")).extracting(JsonNode::asText).containsExactlyInAnyOrder(a, c);
        assertThat(board.str("/elements/0/reference/id")).isEqualTo(c);
        assertThat(board.body().at("/elements/0/reference").size()).isEqualTo(2); // type and id, nothing nested
        Res preview = ok(call(key, "GET", api("/blackboards/" + b + "/preview"), null));
        assertThat(preview.str("/elements/0/blackboardId")).isEqualTo(c);
        Res webList = ok(call(web, "GET", site("/blackboards"), null));
        assertThat(webList.body().at("/1/elements/0/linkedBlackboardId").asLong()).isEqualTo(num(c));

        // Deleting the whole project works despite the cycle.
        ok(call(key, "DELETE", "/v1/projects/" + prj, null));
        assertThat(boards.findByProjectIdOrderById(projectId)).isEmpty();
    }

    @Test
    void deletingABoardRemovesItsElementsElsewhereAndItCanBeRestored() throws Exception {
        String a = mainId(), b = create("Ideas"), c = create("C");
        ok(nest(a, b, 0, 0));
        ok(nest(b, c, 2, 3));
        ok(call(key, "POST", api("/blackboards/" + b + "/elements"), Map.of("text", "keep me", "row", 0, "col", 0)));
        ok(call(key, "POST", api("/blackboards/" + b + "/resize"), Map.of("edge", "RIGHT", "delta", 3)));

        ok(call(web, "DELETE", site("/blackboards/" + num(b)), null));
        assertThat(ok(call(key, "GET", api("/blackboards/" + a), null)).body().get("elements")).isEmpty();
        assertThat(call(key, "GET", api("/blackboards/" + b), null).status()).isEqualTo(404);

        Res trash = ok(call(key, "GET", api("/trash?type=BLACKBOARD"), null));
        assertThat(trash.str("/data/0/originalId")).isEqualTo(b);
        Res restored = ok(call(key, "POST", api("/trash/" + trash.str("/data/0/id") + "/restore"), null));
        assertThat(restored.str("/name")).isEqualTo("Ideas");
        assertThat(restored.body().at("/bounds/maxCol").asInt()).isEqualTo(8);
        Res full = ok(call(key, "GET", api("/blackboards/" + restored.str("/id")), null));
        assertThat(full.body().get("elements")).hasSize(2);
        assertThat(full.str("/elements/0/reference/id")).isEqualTo(c);
        assertThat(full.str("/elements/1/text")).isEqualTo("keep me");
    }

    @Test
    void deletedElementsReturnToTheirOwnBoard() throws Exception {
        String b = create("B");
        String el = ok(call(key, "POST", api("/blackboards/" + b + "/elements"), Map.of("text", "x", "row", 1, "col", 1))).str("/id");
        ok(call(key, "DELETE", api("/blackboard/elements/" + el), null));
        Res trash = ok(call(key, "GET", api("/trash"), null));
        Res back = ok(call(key, "POST", api("/trash/" + trash.str("/data/0/id") + "/restore"), null));
        assertThat(back.str("/blackboardId")).isEqualTo(b);
        assertThat(back.body().get("row").asInt()).isEqualTo(1);
    }

    @Test
    void apiRenamesAndPromotesWithVersionCheck() throws Exception {
        String a = mainId(), b = create("B");
        Res renamed = ok(call(key, "PATCH", api("/blackboards/" + b), Map.of("name", "Better", "main", true)));
        assertThat(renamed.str("/name")).isEqualTo("Better");
        assertThat(renamed.body().get("main").asBoolean()).isTrue();
        assertThat(ok(call(key, "GET", api("/blackboards/" + a), null)).body().get("main").asBoolean()).isFalse();
        assertThat(call(key, "PATCH", api("/blackboards/" + b), Map.of("main", false)).status()).isEqualTo(422);
        assertThat(call(key, "PATCH", api("/blackboards/" + b), Map.of("name", " ")).status()).isEqualTo(422);
        assertThat(call(key, "PATCH", api("/blackboards/" + b), Map.of("name", "Late"), "If-Match", "\"0\"").status()).isEqualTo(412);
        assertThat(ok(call(key, "GET", api("/activity?event=blackboard.*"), null)).body().get("data").size()).isEqualTo(3);
    }

    @Test
    void exportAndDuplicateKeepEveryBoardAndRemapNesting() throws Exception {
        String a = mainId(), b = create("Second");
        ok(nest(a, b, 0, 0));
        ok(nest(b, a, 0, 0));
        ok(call(key, "PATCH", api("/blackboards/" + b), Map.of("main", true)));
        Res dup = ok(call(key, "POST", api("/duplicate"), Map.of("name", "Copy")));
        String copy = null;
        for (int i = 0; i < 50 && copy == null; i++) {
            Res job = ok(call(key, "GET", "/v1/jobs/" + (dup.str("/id").startsWith("job") ? dup.str("/id") : dup.str("/jobId")), null));
            assertThat(job.str("/status")).as(job.body().toString()).isNotEqualTo("FAILED");
            copy = job.str("/result/projectId");
            if (copy == null || copy.equals("null")) { copy = null; Thread.sleep(100); }
        }
        Res list = ok(call(key, "GET", "/v1/projects/" + copy + "/blackboards", null));
        assertThat(list.body().get("data")).hasSize(2);
        JsonNode x = list.body().at("/data/0"), y = list.body().at("/data/1");
        assertThat(x.at("/childBlackboardIds/0").asText()).isEqualTo(y.get("id").asText()).isNotIn(a, b);
        assertThat(y.at("/childBlackboardIds/0").asText()).isEqualTo(x.get("id").asText());
        for (JsonNode n : list.body().get("data")) assertThat(n.get("main").asBoolean()).isEqualTo(n.get("name").asText().equals("Second"));
    }

    @Test
    void outsidersAndOtherProjectsAreKeptOut() throws Exception {
        String b = create("B");
        String stranger = jwt(user("mal"));
        // A non-member gets 404 (not 403) so project ids can't be probed. See ProjectService.
        for (String path : List.of("/blackboards", "/blackboards/" + num(b))) {
            assertThat(call(stranger, "GET", site(path), null).status()).isEqualTo(404);
        }
        assertThat(call(stranger, "POST", site("/blackboards"), Map.of("name", "x")).status()).isEqualTo(404);

        String other = project(key, "Other");
        String foreign = ok(call(key, "GET", "/v1/projects/" + other + "/blackboard", null)).str("/id");
        assertThat(call(key, "GET", api("/blackboards/" + foreign), null).status()).isEqualTo(404);
        assertThat(nest(b, foreign, 0, 0).status()).isEqualTo(422);
        assertThat(call(web, "DELETE", site("/blackboards/" + num(foreign)), null).status()).isEqualTo(404);
    }

    @Test
    void membersCanDeleteOnlyTheirOwnBoards() throws Exception {
        User mate = user("mate");
        tx.executeWithoutResult(s -> workGroups.addMember(groups.findByUsers_Id(leader.getId()).get(0), users.findById(mate.getId()).orElseThrow()));
        String theirs = jwt(mate);
        long leaders = num(create("Leader's"));
        Res own = ok(call(theirs, "POST", site("/blackboards"), Map.of("name", "Mine")));
        assertThat(call(theirs, "DELETE", site("/blackboards/" + leaders), null).status()).isEqualTo(403);
        ok(call(theirs, "DELETE", site("/blackboards/" + own.body().get("id").asLong()), null));
    }

    private List<Long> order(String path, String idField) throws Exception {
        List<Long> ids = new ArrayList<>();
        ok(call(web, "GET", site(path), null)).body().forEach(n -> ids.add(n.at(idField).asLong()));
        return ids;
    }

    @Test
    void blackboardsKeepTheOrderTheyArePutIn() throws Exception {
        long main = num(mainId()), b = num(create("B")), c = num(create("C"));
        assertThat(order("/blackboards", "/info/id")).containsExactly(main, b, c);

        ok(call(web, "POST", site("/blackboards/order"), Map.of("ids", List.of(c, main, b))));
        assertThat(order("/blackboards", "/info/id")).containsExactly(c, main, b);
        assertThat(num(mainId())).as("the order does not change the main board").isEqualTo(main);

        // Added while someone was dragging: it goes last instead of failing. Unknown ids do nothing.
        long d = num(create("D"));
        assertThat(order("/blackboards", "/info/id")).containsExactly(c, main, b, d);
        ok(call(web, "POST", site("/blackboards/order"), Map.of("ids", List.of(b, 999999L, c, main))));
        assertThat(order("/blackboards", "/info/id")).containsExactly(b, c, main, d);

        Res viaApi = ok(call(key, "PUT", api("/blackboards/order"), Map.of("blackboardIds", List.of("bb_" + d, "bb_" + main, "bb_" + b, "bb_" + c))));
        assertThat(viaApi.str("/data/0/id")).isEqualTo("bb_" + d);
        assertThat(order("/blackboards", "/info/id")).containsExactly(d, main, b, c);
        assertThat(call(key, "PUT", api("/blackboards/order"), Map.of("blackboardIds", List.of("bb_" + d))).status()).isEqualTo(422);
        assertThat(call(jwt(user("nosy")), "POST", site("/blackboards/order"), Map.of("ids", List.of(d))).status()).isEqualTo(404);
    }

    @Test
    void theOldestBoardIsStillMainAfterReorderingUnflaggedOnes() throws Exception {
        long old = num(mainId()), newer = num(create("Newer"));
        jdbc.update("UPDATE blackboards SET main_board = FALSE, list_position = 0 WHERE project_id = ?", projectId);
        assertThat(order("/blackboards", "/info/id")).containsExactly(old, newer);
        ok(call(web, "POST", site("/blackboards/order"), Map.of("ids", List.of(newer, old))));
        assertThat(order("/blackboards", "/info/id")).containsExactly(newer, old);
        assertThat(num(mainId())).isEqualTo(old);
    }

    private long shelve(String text) throws Exception {
        return ok(call(web, "POST", site("/blackboard/elements"),
                Map.of("width", 1, "height", 1, "attachmentType", "NONE", "textContent", text))).body().get("id").asLong();
    }

    private List<Long> shelf() throws Exception {
        List<JsonNode> staged = new ArrayList<>();
        ok(call(web, "GET", site("/blackboard"), null)).body().get("elements").forEach(e -> { if (e.get("row").isNull()) staged.add(e); });
        staged.sort(java.util.Comparator.<JsonNode>comparingInt(e -> e.get("shelfPosition").asInt()).thenComparingLong(e -> e.get("id").asLong()));
        return staged.stream().map(e -> e.get("id").asLong()).toList();
    }

    @Test
    void theShelfKeepsItsOrderAndNewArrivalsGoLast() throws Exception {
        long board = num(mainId()), a = shelve("a"), b = shelve("b"), c = shelve("c");
        jdbc.update("UPDATE blackboard_elements SET shelf_position = 0 WHERE blackboard_id = ?", board); // rows from before the column
        assertThat(shelf()).containsExactly(a, b, c);
        ok(call(web, "POST", site("/blackboards/" + board + "/shelf/order"), Map.of("ids", List.of(c, a, b))));
        assertThat(shelf()).containsExactly(c, a, b);

        // Placing one and taking it back puts it at the end.
        ok(call(web, "PATCH", site("/blackboard/elements/" + c + "/geometry"), Map.of("row", 0, "col", 0, "width", 1, "height", 1)));
        assertThat(shelf()).containsExactly(a, b);
        ok(call(web, "PATCH", site("/blackboard/elements/" + c + "/unstage"), Map.of()));
        assertThat(shelf()).containsExactly(a, b, c);

        ok(call(key, "PUT", api("/blackboards/bb_" + board + "/shelf/order"), Map.of("elementIds", List.of("el_" + b, "el_" + c, "el_" + a))));
        assertThat(shelf()).containsExactly(b, c, a);
        assertThat(call(key, "PUT", api("/blackboards/bb_" + board + "/shelf/order"), Map.of("elementIds", List.of("el_" + b))).status()).isEqualTo(422);
    }

    @Test
    void simultaneousChangesNeitherOverlapNorFail() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> work = new ArrayList<>();
            // First access from many tabs at once must still create a single board.
            for (int i = 0; i < 8; i++) work.add(() -> call(web, "GET", site("/blackboards"), null).status());
            for (Future<Integer> f : pool.invokeAll(work)) assertThat(f.get()).isEqualTo(200);
            assertThat(boards.findByProjectIdOrderById(projectId)).hasSize(1);

            work.clear();
            for (int i = 0; i < 8; i++) work.add(() -> call(web, "POST", site("/blackboard/elements"),
                    Map.of("row", 0, "col", 0, "width", 2, "height", 2, "attachmentType", "NONE", "textContent", "me first")).status());
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> f : pool.invokeAll(work)) results.add(f.get());
            assertThat(results).containsOnlyOnce(200).containsOnly(200, 409);
        } finally {
            pool.shutdownNow();
        }
    }
}
