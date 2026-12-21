package com.twinchainstudios.ourkanban.api;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

class ContentApiTest extends ApiTestSupport {

    @Test
    void eventsCalendarAndFeeds() throws Exception {
        String key = key(user("dana"), "write", "admin");
        String prj = project(key, "Cal");
        Res ev = call(key, "POST", "/v1/projects/" + prj + "/events",
                Map.of("title", "Standup", "startsAt", "2027-01-04T09:00:00Z", "endsAt", "2027-01-04T09:15:00Z",
                        "recurrence", "FREQ=WEEKLY;COUNT=4"));
        assertThat(ev.status()).as(ev.body().toString()).isEqualTo(201);
        call(key, "POST", "/v1/projects/" + prj + "/tasks", Map.of("title", "Ship", "endDate", "2027-01-10"));

        Res cal = call(key, "GET", "/v1/projects/" + prj + "/calendar?from=2027-01-01&to=2027-01-31", null);
        assertThat(cal.status()).as(cal.body().toString()).isEqualTo(200);
        assertThat(cal.body().get("data").size()).isEqualTo(5); // 4 occurrences + 1 task

        Res rsvp = call(key, "POST", "/v1/projects/" + prj + "/events/" + ev.str("/id") + "/rsvp", Map.of("response", "ACCEPTED"));
        assertThat(rsvp.status()).as(rsvp.body().toString()).isEqualTo(200);

        Res feed = call(key, "POST", "/v1/me/calendar-feeds", Map.of("projectIds", List.of(prj)));
        assertThat(feed.status()).as(feed.body().toString()).isEqualTo(201);
        String url = feed.str("/feeds/0/url").replace("/api", "");
        var ics = mvc.perform(get(url)).andReturn().getResponse();
        assertThat(ics.getStatus()).isEqualTo(200);
        assertThat(ics.getContentAsString()).contains("BEGIN:VCALENDAR", "Standup");
        assertThat(mvc.perform(get("/v1/projects/" + prj + "/calendar.ics?token=wrong")).andReturn().getResponse().getStatus()).isEqualTo(401);

        assertThat(call(key, "DELETE", "/v1/projects/" + prj + "/events/" + ev.str("/id"), null).status()).isEqualTo(204);
        Res trash = call(key, "GET", "/v1/projects/" + prj + "/trash", null);
        Res restored = call(key, "POST", "/v1/projects/" + prj + "/trash/" + trash.str("/data/0/id") + "/restore", null);
        assertThat(restored.status()).as(restored.body().toString()).isEqualTo(201);
        assertThat(restored.str("/title")).isEqualTo("Standup");
    }

    @Test
    void blackboardAndFiles() throws Exception {
        String key = key(user("erin"), "write", "admin");
        String prj = project(key, "Board");
        Res note = call(key, "POST", "/v1/projects/" + prj + "/blackboard/elements", Map.of("type", "TEXT", "text", "hello", "row", 0, "col", 0, "width", 2));
        assertThat(note.status()).as(note.body().toString()).isEqualTo(201);
        Res overlap = call(key, "POST", "/v1/projects/" + prj + "/blackboard/elements", Map.of("type", "TEXT", "text", "x", "row", 0, "col", 1));
        assertThat(overlap.status()).isEqualTo(409);
        Res staged = call(key, "POST", "/v1/projects/" + prj + "/blackboard/elements", Map.of("type", "TEXT", "text", "later"));
        assertThat(staged.body().get("staged").asBoolean()).isTrue();
        Res task = call(key, "POST", "/v1/projects/" + prj + "/tasks", Map.of("title", "T"));
        Res ref = call(key, "POST", "/v1/projects/" + prj + "/blackboard/elements",
                Map.of("attachmentType", "TASK_REFERENCE", "reference", Map.of("type", "TASK", "id", task.str("/id"))));
        assertThat(ref.status()).as(ref.body().toString()).isEqualTo(201);
        assertThat(ref.str("/reference/id")).isEqualTo(task.str("/id"));

        Res grow = call(key, "POST", "/v1/projects/" + prj + "/blackboard/resize", Map.of("edge", "RIGHT", "delta", 2));
        assertThat(grow.body().at("/bounds/maxCol").asInt()).isEqualTo(7);
        Res shrinkBlocked = call(key, "POST", "/v1/projects/" + prj + "/blackboard/resize", Map.of("edge", "LEFT", "delta", -1));
        assertThat(shrinkBlocked.status()).isEqualTo(409);

        assertThat(call(key, "DELETE", "/v1/projects/" + prj + "/blackboard/elements/" + note.str("/id"), null).status()).isEqualTo(204);
        Res board = call(key, "GET", "/v1/projects/" + prj + "/blackboard", null);
        assertThat(board.body().get("elements").size()).isEqualTo(2);

        var upload = mvc.perform(multipart("/v1/files").file(new MockMultipartFile("file", "notes.txt", "text/plain", "hi there".getBytes()))
                .param("projectId", prj).header("Authorization", key)).andReturn().getResponse();
        assertThat(upload.getStatus()).as(upload.getContentAsString()).isEqualTo(201);
        var file = json.readTree(upload.getContentAsString());
        String signed = file.get("url").asText().replace("/api", "");
        var content = mvc.perform(get(signed)).andReturn().getResponse();
        assertThat(content.getContentAsString()).isEqualTo("hi there");
        Res attach = call(key, "POST", "/v1/projects/" + prj + "/tasks/" + task.str("/id") + "/attachments", Map.of("fileId", file.get("id").asText()));
        assertThat(attach.status()).as(attach.body().toString()).isEqualTo(201);
        assertThat(call(key, "GET", "/v1/projects/" + prj + "/files", null).body().get("data").size()).isEqualTo(1);
        Res unsafe = call(key, "POST", "/v1/files", Map.of("url", "http://127.0.0.1/secret"));
        assertThat(unsafe.status()).isEqualTo(422);
        assertThat(call(key, "DELETE", "/v1/files/" + file.get("id").asText(), null).status()).isEqualTo(204);
        assertThat(call(key, "GET", "/v1/projects/" + prj + "/tasks/" + task.str("/id"), null).body().get("attachmentCount").asInt()).isZero();
    }
}
