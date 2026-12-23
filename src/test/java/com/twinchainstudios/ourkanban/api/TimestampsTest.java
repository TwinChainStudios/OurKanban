package com.twinchainstudios.ourkanban.api;

import com.twinchainstudios.ourkanban.api.core.TimestampBackfill;
import com.twinchainstudios.ourkanban.model.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** createdAt and updatedAt must be the object's own dates, not when the API first looked at it. */
class TimestampsTest extends ApiTestSupport {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private TimestampBackfill backfill;

    private static Long raw(String id) { return Long.valueOf(id.substring(id.indexOf('_') + 1)); }

    private void isNow(String value) {
        assertThat(value).isNotNull();
        assertThat(Duration.between(Instant.parse(value), Instant.now()).abs()).isLessThan(Duration.ofSeconds(20));
    }

    /** Makes a row look like one from before the columns existed, first seen by the API just now. */
    private void forget(String table, Long id) {
        jdbc.update("UPDATE " + table + " SET created_at = NULL, updated_at = NULL WHERE id = ?", id);
    }

    @Test
    void newObjectsHaveTheirDateAndKeepIt() throws Exception {
        String auth = jwt(user("ts"));
        // Created through the web app's own endpoints, read later through the API.
        Long group = call(auth, "POST", "/workgroups", Map.of("name", "Dates")).body().get("id").asLong();
        jdbc.update("UPDATE work_groups SET created_at = ? WHERE id = ?", java.sql.Timestamp.from(Instant.parse("2026-01-02T03:04:05Z")), group);
        Res first = call(auth, "GET", "/v1/workgroups/wg_" + group, null);
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.str("/createdAt")).startsWith("2026-01-0");
        isNow(first.str("/updatedAt"));

        String project = project(auth, "Dated");
        Res task = call(auth, "POST", "/v1/projects/" + project + "/tasks", Map.of("title", "t"));
        isNow(task.str("/createdAt"));
        isNow(call(auth, "GET", "/v1/projects/" + project, null).str("/createdAt"));
        isNow(call(auth, "GET", "/v1/projects/" + project + "/members/me", null).body().findPath("joinedAt").asText(null));
        Res renamed = call(auth, "PATCH", "/v1/projects/" + project + "/tasks/" + task.str("/id"), Map.of("title", "u"));
        assertThat(Instant.parse(renamed.str("/createdAt"))).isCloseTo(Instant.parse(task.str("/createdAt")), org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MILLIS));
        assertThat(Instant.parse(renamed.str("/updatedAt"))).isAfter(Instant.parse(task.str("/createdAt")));
    }

    @Test
    void oldObjectsGetTheirDateFromTheActivityLogOrNone() throws Exception {
        User u = user("old");
        String auth = jwt(u);
        String logged = project(auth, "Logged"), unknown = project(auth, "Unknown");
        String task = call(auth, "POST", "/v1/projects/" + unknown + "/tasks", Map.of("title", "t")).str("/id");
        forget("projects", raw(logged));
        forget("projects", raw(unknown));
        forget("tasks", raw(task));
        jdbc.update("UPDATE activity_entries SET occurred_at = ? WHERE subject_id = ?", java.sql.Timestamp.from(Instant.parse("2026-05-06T12:00:00Z")), logged);
        jdbc.update("DELETE FROM activity_entries WHERE subject_id IN (?, ?)", unknown, task);
        backfill.run(null);

        Res known = call(auth, "GET", "/v1/projects/" + logged, null);
        assertThat(known.str("/createdAt")).startsWith("2026-05-06");
        assertThat(known.str("/updatedAt")).startsWith("2026-05-06");
        Res none = call(auth, "GET", "/v1/projects/" + unknown, null);
        assertThat(none.body().get("createdAt").isNull()).as(none.body().toString()).isTrue();
        assertThat(none.body().get("updatedAt").isNull()).isTrue();

        // Unknown dates must not break what reads them.
        assertThat(call(auth, "GET", "/v1/projects?sort=-updatedAt", null).status()).isEqualTo(200);
        for (String path : new String[] {"/tasks?sort=createdAt", "/tasks?sort=-updatedAt", "/tasks?updatedSince=2026-01-01T00:00:00Z", "/stats", "/snapshot"}) {
            assertThat(call(auth, "GET", "/v1/projects/" + unknown + path, null).status()).as(path).isEqualTo(200);
        }
        Res edited = call(auth, "PATCH", "/v1/projects/" + unknown + "/tasks/" + task, Map.of("title", "changed"));
        assertThat(edited.body().get("createdAt").isNull()).isTrue();
        isNow(call(auth, "GET", "/v1/projects/" + unknown + "/tasks/" + task, null).str("/updatedAt"));
    }
}
