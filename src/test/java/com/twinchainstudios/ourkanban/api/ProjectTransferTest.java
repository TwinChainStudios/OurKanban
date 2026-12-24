package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.twinchainstudios.ourkanban.api.model.StoredFile;
import com.twinchainstudios.ourkanban.api.repo.StoredFileRepo;
import com.twinchainstudios.ourkanban.api.service.FileStore;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import com.twinchainstudios.ourkanban.service.domain.WorkGroupService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Taking a whole project to another account: export, import with temporary names, and assigning those to people. */
class ProjectTransferTest extends ApiTestSupport {

    @Autowired WorkGroupRepository groups;
    @Autowired WorkGroupService workGroups;
    @Autowired StoredFileRepo files;
    @Autowired FileStore fileStore;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    User ana, ben;
    String anaKey, benKey, prj;

    @BeforeEach
    void setUp() throws Exception {
        ana = user("ana");
        ben = user("ben");
        anaKey = key(ana, "write", "admin");
        benKey = key(ben, "write", "admin");
        prj = projectWith(ana, anaKey, "Moon base", ben);
    }

    // ---------- helpers ----------

    private String projectWith(User leader, String key, String name, User... mates) throws Exception {
        String group = ok(call(key, "POST", "/v1/workgroups", Map.of("name", name + " group"))).str("/id");
        for (User mate : mates) join(group, mate);
        return ok(call(key, "POST", "/v1/workgroups/" + group + "/projects", Map.of("name", name))).str("/id");
    }

    private void join(String group, User mate) {
        tx.executeWithoutResult(s -> workGroups.addMember(groups.findById(Long.parseLong(group.substring(group.indexOf('_') + 1))).orElseThrow(),
                users.findById(mate.getId()).orElseThrow()));
    }

    private String groupOf(String key, String project) throws Exception {
        return ok(call(key, "GET", "/v1/projects/" + project, null)).str("/workGroupId");
    }

    private Res ok(Res r) {
        assertThat(r.status()).as(r.body().toString()).isBetween(200, 299);
        return r;
    }

    private Res get(String key, String project, String path) throws Exception {
        return ok(call(key, "GET", "/v1/projects/" + project + path, null));
    }

    private Res post(String key, String project, String path, Object body) throws Exception {
        return ok(call(key, "POST", "/v1/projects/" + project + path, body));
    }

    private JsonNode finish(String key, Res started) throws Exception {
        ok(started);
        for (int i = 0; i < 200; i++) {
            Res job = ok(call(key, "GET", "/v1/jobs/" + started.str("/id"), null));
            if (Set.of("SUCCEEDED", "FAILED").contains(job.str("/status"))) return job.body();
            Thread.sleep(50);
        }
        throw new AssertionError("the job never finished");
    }

    private JsonNode result(String key, Res started) throws Exception {
        JsonNode job = finish(key, started);
        assertThat(job.path("status").asText()).as(job.toString()).isEqualTo("SUCCEEDED");
        return job.get("result");
    }

    private byte[] download(String key, String fileId) throws Exception {
        return mvc.perform(request(org.springframework.http.HttpMethod.GET, "/v1/files/" + fileId + "/content").header("Authorization", key))
                .andReturn().getResponse().getContentAsByteArray();
    }

    private ObjectNode export(String key, String project) throws Exception {
        JsonNode r = result(key, post(key, project, "/exports", Map.of("format", "JSON")));
        return (ObjectNode) json.readTree(download(key, r.get("fileId").asText()));
    }

    private String upload(String key, Object content) throws Exception {
        byte[] bytes = content instanceof byte[] b ? b : content instanceof String s ? s.getBytes() : json.writeValueAsBytes(content);
        var r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v1/files/import?name=project.json")
                .header("Authorization", key).contentType("application/octet-stream").content(bytes)).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        return json.readTree(r.getContentAsString()).get("id").asText();
    }

    private String uploadFile(String key, String name, String type, byte[] bytes) throws Exception {
        var r = mvc.perform(multipart("/v1/files").file(new MockMultipartFile("file", name, type, bytes)).header("Authorization", key)).andReturn().getResponse();
        return json.readTree(r.getContentAsString()).get("id").asText();
    }

    private JsonNode importFile(String key, String group, Object content, Map<String, String> people) throws Exception {
        return result(key, call(key, "POST", "/v1/workgroups/" + group + "/imports",
                Map.of("fileId", upload(key, content), "source", "OURKANBAN", "people", people)));
    }

    private String memberId(String key, String project, String displayName) throws Exception {
        return member(key, project, displayName).get("id").asText();
    }

    private JsonNode member(String key, String project, String displayName) throws Exception {
        for (JsonNode m : get(key, project, "/members").body().get("data")) if (m.get("displayName").asText().equals(displayName)) return m;
        throw new AssertionError("no member called " + displayName);
    }

    private static JsonNode named(JsonNode list, String field, String value) {
        for (JsonNode n : list) if (value.equals(n.path(field).asText())) return n;
        throw new AssertionError("no " + field + " = " + value + " in " + list);
    }

    private static byte[] png() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private static byte[] pdf() throws Exception {
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** A project that uses everything, with Ana and Ben both taking part. */
    private void fill() throws Exception {
        ok(call(anaKey, "PATCH", "/v1/projects/" + prj, Map.of("description", "To the moon", "color", "#112233")));
        String anaM = memberId(anaKey, prj, ana.getUsername()), benM = memberId(anaKey, prj, ben.getUsername());
        ok(call(anaKey, "PUT", "/v1/projects/" + prj + "/custom-fields", Map.of("fields", List.of(
                Map.of("key", "reviewer", "name", "Reviewer", "type", "user"), Map.of("key", "size", "name", "Size", "type", "number")))));
        String label = post(anaKey, prj, "/labels", Map.of("name", "urgent", "color", "#FF0000")).str("/id");
        String done = named(get(anaKey, prj, "/columns").body().get("data"), "name", "DONE").get("id").asText();
        post(anaKey, prj, "/drawers", Map.of("name", "Sprint 1", "startDate", "2026-01-01", "endDate", "2026-01-15"));
        String drawer = post(anaKey, prj, "/drawers", Map.of("name", "Sprint 2")).str("/id");
        String t1 = post(benKey, prj, "/tasks", Map.of("title", "Build rocket", "description", "Big **one**", "priority", "HIGH",
                "startDate", "2026-01-02", "endDate", "2026-02-03", "assigneeIds", List.of(anaM), "labelIds", List.of(label), "estimate", 5, "drawerId", drawer,
                "customFields", Map.of("reviewer", benM, "size", 3))).str("/id");
        String t2 = post(anaKey, prj, "/tasks", Map.of("title", "Launch", "columnId", done, "assigneeIds", List.of(benM))).str("/id");
        post(anaKey, prj, "/tasks/" + t2 + "/dependencies", Map.of("blockedByTaskId", t1));
        ok(call(benKey, "PUT", "/v1/projects/" + prj + "/tasks/" + t1 + "/watchers/me", null));
        post(anaKey, prj, "/tasks/" + t1 + "/checklist", Map.of("text", "Engine", "assigneeId", benM));
        String c1 = post(benKey, prj, "/tasks/" + t1 + "/comments", Map.of("body", "Look @ana", "mentions", List.of(anaM))).str("/id");
        post(anaKey, prj, "/tasks/" + t1 + "/comments", Map.of("body", "Seen", "parentId", c1));
        ok(call(anaKey, "PUT", "/v1/projects/" + prj + "/tasks/" + t1 + "/comments/" + c1 + "/reactions/👍", null));
        ok(call(benKey, "PUT", "/v1/projects/" + prj + "/tasks/" + t1 + "/comments/" + c1 + "/reactions/👍", null));
        post(benKey, prj, "/tasks/" + t1 + "/attachments", Map.of("fileId", uploadFile(benKey, "plan.txt", "text/plain", "the plan".getBytes())));
        post(anaKey, prj, "/tasks/" + t1 + "/attachments", Map.of("url", "https://example.com/spec"));
        String ev = post(benKey, prj, "/events", Map.of("title", "Review", "type", "Meeting", "startsAt", "2026-03-04T10:00:00Z", "endsAt", "2026-03-04T11:00:00Z",
                "location", "Room 1", "recurrence", "FREQ=WEEKLY;COUNT=3", "attendeeIds", List.of(anaM, benM), "linkedTaskIds", List.of(t1))).str("/id");
        post(anaKey, prj, "/events/" + ev + "/rsvp", Map.of("response", "DECLINED"));
        String second = post(anaKey, prj, "/blackboards", Map.of("name", "Ideas")).str("/id");
        String on = "/blackboards/" + second + "/elements";
        post(benKey, prj, on, Map.of("text", "Hello", "row", 0, "col", 0));
        post(benKey, prj, on, Map.of("attachmentType", "TASK_REFERENCE", "reference", Map.of("id", t1), "row", 0, "col", 1));
        post(anaKey, prj, on, Map.of("attachmentType", "IMAGE", "fileId", uploadFile(anaKey, "pic.png", "image/png", png()), "row", 1, "col", 0));
        post(anaKey, prj, on, Map.of("attachmentType", "PDF", "fileId", uploadFile(anaKey, "manual.pdf", "application/pdf", pdf())));
        post(anaKey, prj, "/announcements", Map.of("text", "Welcome aboard"));
        for (String css : List.of("a{color:red}", "a{color:blue}")) {
            post(benKey, prj, "/themes", Map.of("name", "Theme " + css, "files", List.of(Map.of("path", "theme.css", "content", css))));
        }
        long id = Long.parseLong(t1.substring(4));
        jdbc.update("update tasks set created_at = ?, updated_at = ? where id = ?", java.sql.Timestamp.from(Instant.parse("2025-05-01T08:00:00Z")),
                java.sql.Timestamp.from(Instant.parse("2025-06-01T08:00:00Z")), id);
    }

    // ---------- tests ----------

    @Test
    void aProjectArrivesWholeInAnotherAccountUnderTemporaryNames() throws Exception {
        fill();
        ObjectNode file = export(anaKey, prj);
        assertThat(file.toString()).doesNotContain(ana.getEmail()).doesNotContain(ben.getEmail());

        User cleo = user("cleo");
        String cleoKey = key(cleo, "write", "admin");
        String group = groupOf(cleoKey, projectWith(cleo, cleoKey, "Unrelated"));
        Res preview = ok(call(cleoKey, "POST", "/v1/workgroups/" + group + "/imports?dryRun=true",
                Map.of("fileId", upload(cleoKey, file), "source", "OURKANBAN")));
        assertThat(preview.body().at("/wouldCreate/tasks").asInt()).isEqualTo(2);
        assertThat(preview.body().get("people")).hasSize(2).allMatch(p -> p.get("suggestedUserId").isNull());

        JsonNode done = importFile(cleoKey, group, file, Map.of());
        assertThat(done.get("warnings")).as(done.toString()).isEmpty();
        assertThat(done.at("/created/temporaryNames").asInt()).isEqualTo(2);
        String copy = done.get("projectId").asText();

        // The members: Cleo, and two names nobody can sign in as.
        assertThat(member(cleoKey, copy, cleo.getUsername()).get("placeholder").asBoolean()).isFalse();
        JsonNode anaT = member(cleoKey, copy, ana.getUsername()), benT = member(cleoKey, copy, ben.getUsername());
        assertThat(anaT.get("placeholder").asBoolean()).isTrue();
        assertThat(anaT.get("roleIds")).isEmpty();
        assertThat(call(anaKey, "GET", "/v1/projects/" + copy, null).status()).isIn(403, 404);

        // Exporting the copy gives the same project again, but for ids.
        assertThat(comparable(export(cleoKey, copy), cleo)).isEqualTo(comparable(file, cleo));

        JsonNode tasks = get(cleoKey, copy, "/tasks").body().get("data");
        JsonNode rocket = named(tasks, "title", "Build rocket");
        assertThat(rocket.get("authorId")).isEqualTo(benT.get("id"));
        assertThat(rocket.at("/assigneeIds/0")).isEqualTo(anaT.get("id"));
        assertThat(rocket.at("/customFields/reviewer")).isEqualTo(benT.get("id"));
        assertThat(rocket.get("createdAt").asText()).startsWith("2025-05-01T08:00:00");
        assertThat(rocket.get("updatedAt").asText()).startsWith("2025-06-01T08:00:00");
        assertThat(named(tasks, "title", "Launch").at("/blockedBy/0")).isEqualTo(rocket.get("id"));
        JsonNode attachments = get(cleoKey, copy, "/tasks/" + rocket.get("id").asText() + "/attachments").body().get("data");
        String fileId = null;
        for (JsonNode a : attachments) if (a.hasNonNull("file")) fileId = a.at("/file/id").asText();
        assertThat(new String(download(cleoKey, fileId))).isEqualTo("the plan");
        // Themes keep their order and author, but a member has to look at them before everyone gets one.
        JsonNode themes = get(cleoKey, copy, "/themes").body().get("data");
        assertThat(List.of(themes.at("/0/name").asText(), themes.at("/1/name").asText())).containsExactly("Theme a{color:blue}", "Theme a{color:red}");
        assertThat(themes.at("/0/uploadedById")).isEqualTo(benT.get("id"));
        assertThat(get(cleoKey, copy, "/theme").body().get("activeThemeId").isNull()).isTrue();
        // The next task does not repeat a number.
        assertThat(post(cleoKey, copy, "/tasks", Map.of("title", "New")).body().get("number").asInt()).isEqualTo(3);
        // The web app reads the same project.
        assertThat(call(jwt(cleo), "GET", "/projects/" + copy.substring(4) + "/blackboards", null).status()).isEqualTo(200);
        JsonNode space = ok(call(jwt(cleo), "GET", "/personal-space", null)).body();
        JsonNode shown = named(named(space.get("projects"), "name", "Moon base").get("members"), "username", ben.getUsername());
        assertThat(shown.get("placeholder").asBoolean()).isTrue();
        assertThat(shown.get("userId").isNull()).isTrue();
    }

    /** What an export says once ids, which are new in every import, are replaced by what they point to. */
    private String comparable(ObjectNode export, User importer) throws Exception {
        Map<String, String> meaning = new HashMap<>();
        for (JsonNode m : export.get("members")) meaning.put(m.get("id").asText(), "person " + m.get("displayName").asText());
        for (JsonNode c : export.get("columns")) meaning.put(c.get("id").asText(), "column " + c.get("name").asText());
        for (JsonNode d : export.get("drawers")) meaning.put(d.get("id").asText(), "drawer " + d.get("name").asText());
        for (JsonNode l : export.get("labels")) meaning.put(l.get("id").asText(), "label " + l.get("name").asText());
        for (JsonNode t : export.get("tasks")) {
            meaning.put(t.get("id").asText(), "task " + t.get("title").asText());
            for (JsonNode c : t.get("comments")) meaning.put(c.get("id").asText(), "comment " + c.get("body").asText());
        }
        for (JsonNode e : export.get("events")) meaning.put(e.get("id").asText(), "event " + e.get("title").asText());
        for (JsonNode b : export.get("blackboards")) meaning.put(b.get("id").asText(), "board " + b.path("name").asText());
        for (JsonNode f : export.get("files")) meaning.put(f.get("id").asText(), "file " + f.get("mimeType").asText() + " " + f.get("name").asText().replaceAll("^\\d+.*(?=\\.(png|jpg))", ""));
        ObjectNode out = json.createObjectNode();
        out.set("description", export.at("/project/description"));
        out.set("color", export.at("/project/color"));
        out.set("structure", export.at("/project/structure"));
        for (String section : List.of("columns", "drawers", "labels", "tasks", "events", "blackboards", "announcements", "themes")) out.set(section, clean(export.get(section), meaning));
        ArrayNode people = out.putArray("people");
        for (JsonNode m : export.get("members")) if (!m.get("displayName").asText().equals(importer.getUsername())) people.add(m.get("displayName"));
        return json.writerWithDefaultPrettyPrinter().writeValueAsString(out);
    }

    /** Leaves out what is meant to change: ids of its own, revisions, links to files here, and when it was imported. */
    private JsonNode clean(JsonNode n, Map<String, String> meaning) {
        if (n.isTextual()) return json.getNodeFactory().textNode(meaning.getOrDefault(n.asText(), n.asText()));
        if (n.isArray()) {
            ArrayNode out = json.createArrayNode();
            List<JsonNode> items = new ArrayList<>();
            n.forEach(i -> items.add(clean(i, meaning)));
            items.sort(Comparator.comparing(JsonNode::toString));
            return out.addAll(items);
        }
        if (!n.isObject()) return n;
        ObjectNode out = json.createObjectNode();
        Set<String> changes = Set.of("projectId", "revision", "version", "imageUrl", "pdfUrl", "pdfThumbnailUrl", "pdf", "url", "completedAt", "active",
                "watcherIds"); // watching is being notified, which a name without account cannot be
        n.fields().forEachRemaining(f -> {
            boolean ownLink = f.getKey().equals("url") && f.getValue().asText().startsWith("https://example.com");
            boolean ownId = f.getKey().equals("id") && !meaning.containsKey(f.getValue().asText());
            boolean date = Set.of("createdAt", "updatedAt", "attachedAt").contains(f.getKey());
            if (changes.contains(f.getKey()) && !ownLink || ownId || date) return;
            out.set(meaning.getOrDefault(f.getKey(), f.getKey()), clean(f.getValue(), meaning));
        });
        return out;
    }

    @Test
    void peopleInTheGroupCanBeChosenWhenImporting() throws Exception {
        fill();
        ObjectNode file = export(anaKey, prj);
        String group = groupOf(anaKey, prj);
        Res preview = ok(call(anaKey, "POST", "/v1/workgroups/" + group + "/imports?dryRun=true", Map.of("fileId", upload(anaKey, file), "source", "OURKANBAN")));
        Map<String, String> people = new HashMap<>();
        for (JsonNode p : preview.body().get("people")) people.put(p.get("id").asText(), p.get("suggestedUserId").asText());
        assertThat(people.values()).containsExactlyInAnyOrder("usr_" + ana.getId(), "usr_" + ben.getId());

        JsonNode done = importFile(anaKey, group, file, people);
        assertThat(done.at("/created/temporaryNames").asInt()).isZero();
        String copy = done.get("projectId").asText();
        assertThat(get(anaKey, copy, "").str("/name")).isEqualTo("Moon base (2)");
        JsonNode rocket = named(get(anaKey, copy, "/tasks").body().get("data"), "title", "Build rocket");
        assertThat(rocket.get("authorId").asText()).isEqualTo(memberId(anaKey, copy, ben.getUsername()));

        Res stranger = call(anaKey, "POST", "/v1/workgroups/" + group + "/imports",
                Map.of("fileId", upload(anaKey, file), "source", "OURKANBAN", "people", Map.of(people.keySet().iterator().next(), "usr_" + user("out").getId())));
        assertThat(stranger.status()).isEqualTo(422);
        assertThat(call(benKey, "POST", "/v1/workgroups/" + group + "/imports", Map.of("fileId", upload(benKey, file), "source", "OURKANBAN")).status()).isEqualTo(403);
    }

    @Test
    void theLeaderGivesATemporaryNameToSomeoneWithEverythingItHad() throws Exception {
        fill();
        ObjectNode file = export(anaKey, prj);
        User cleo = user("cleo"), dan = user("dan");
        String cleoKey = key(cleo, "write", "admin"), danKey = key(dan, "write", "admin");
        String group = groupOf(cleoKey, projectWith(cleo, cleoKey, "Unrelated", dan));
        String copy = importFile(cleoKey, group, file, Map.of()).get("projectId").asText();
        String anaT = memberId(cleoKey, copy, ana.getUsername()), benT = memberId(cleoKey, copy, ben.getUsername());
        String danM = memberId(cleoKey, copy, dan.getUsername()), cleoM = memberId(cleoKey, copy, cleo.getUsername());
        String rocket = named(get(cleoKey, copy, "/tasks").body().get("data"), "title", "Build rocket").get("id").asText();
        JsonNode comments = get(cleoKey, copy, "/tasks/" + rocket + "/comments").body().get("data");
        String bens = named(comments, "body", "Look @ana").get("id").asText();
        // Dan already reacted the same way and was already invited: neither may end up twice.
        ok(call(danKey, "PUT", "/v1/projects/" + copy + "/tasks/" + rocket + "/comments/" + bens + "/reactions/👍", null));
        String ev = get(cleoKey, copy, "/events").body().at("/data/0/id").asText();
        post(danKey, copy, "/events/" + ev + "/rsvp", Map.of("response", "ACCEPTED"));
        ok(call(cleoKey, "DELETE", "/v1/projects/" + copy + "/tasks/" + named(get(cleoKey, copy, "/tasks").body().get("data"), "title", "Launch").get("id").asText(), null));

        String path = "/members/" + benT + "/assign";
        assertThat(call(danKey, "POST", "/v1/projects/" + copy + path, Map.of("toMemberId", danM)).status()).isEqualTo(403);
        assertThat(call(cleoKey, "POST", "/v1/projects/" + copy + "/members/" + danM + "/assign", Map.of("toMemberId", cleoM)).status()).isEqualTo(409);
        assertThat(call(cleoKey, "POST", "/v1/projects/" + copy + path, Map.of("toMemberId", benT)).status()).isEqualTo(422);
        assertThat(call(cleoKey, "POST", "/v1/projects/" + copy + path, Map.of("toMemberId", memberId(anaKey, prj, ana.getUsername()))).status()).isEqualTo(422);
        assertThat(call(cleoKey, "PATCH", "/v1/projects/" + copy + "/members/" + benT, Map.of("roleIds", List.of())).status()).isEqualTo(422);
        post(cleoKey, copy, path + "?dryRun=true", Map.of("toMemberId", danM));
        assertThat(memberId(cleoKey, copy, ben.getUsername())).isEqualTo(benT);

        Res assigned = post(cleoKey, copy, path, Map.of("toMemberId", danM));
        assertThat(assigned.body().at("/passedOn/tasksCreated").asInt()).isEqualTo(1);

        ObjectNode after = export(cleoKey, copy);
        assertThat(after.toString()).doesNotContain("\"" + benT + "\"").contains("\"" + danM + "\"");
        assertThat(get(cleoKey, copy, "/members").body().get("data")).hasSize(3);
        JsonNode task = named(get(cleoKey, copy, "/tasks").body().get("data"), "title", "Build rocket");
        assertThat(task.get("authorId").asText()).isEqualTo(danM);
        assertThat(task.at("/customFields/reviewer").asText()).isEqualTo(danM);
        assertThat(task.at("/assigneeIds/0").asText()).isEqualTo(anaT);
        JsonNode comment = named(get(cleoKey, copy, "/tasks/" + rocket + "/comments").body().get("data"), "body", "Look @ana");
        assertThat(comment.get("authorId").asText()).isEqualTo(danM);
        assertThat(comment.get("reactions").toString()).contains(danM).contains(anaT);
        JsonNode event = get(cleoKey, copy, "/events/" + ev + "?expand=rsvps").body();
        for (JsonNode a : get(cleoKey, copy, "/tasks/" + rocket + "/attachments").body().get("data")) {
            assertThat(a.get("addedById").asText()).isEqualTo(a.get("type").asText().equals("FILE") ? "usr_" + dan.getId() : "null");
        }
        assertThat(event.get("attendeeIds")).hasSize(2);
        assertThat(event.at("/rsvps/" + danM).asText()).isEqualTo("ACCEPTED");
        assertThat(ok(call(danKey, "GET", "/v1/me/notifications", null)).body().toString()).contains("is now yours");
        assertThat(get(cleoKey, copy, "/activity?event=member.assigned").body().get("data")).hasSize(1);

        // What was in the trash belongs to Dan too.
        String trashId = get(cleoKey, copy, "/trash").body().at("/data/0/id").asText();
        post(cleoKey, copy, "/trash/" + trashId + "/restore", null);
        assertThat(named(get(cleoKey, copy, "/tasks").body().get("data"), "title", "Launch").at("/assigneeIds/0").asText()).isEqualTo(danM);
    }

    @Test
    void aHostileFileCannotDoHarm() throws Exception {
        String group = groupOf(anaKey, prj);
        String foreignTask = post(anaKey, prj, "/tasks", Map.of("title", "Private")).str("/id");
        ObjectNode file = (ObjectNode) json.readTree("""
            {"format":"ourkanban/v2","unknown":{"a":[1]},
             "project":{"name":"%s","color":"red;background:url(x)","workGroupId":"wg_1","structure":{
                "roles":[{"name":"Boss","permissions":["PROJECT_VIEW","NOT_A_PERMISSION"]},null,{"name":"Boss"}],
                "customFields":[{"key":"!!","type":"nope"}],"settings":{"defaultColumnId":"col_1","estimateUnit":7,"evil":true}}},
             "columns":[{"id":"c","name":"A","color":"javascript:1","wipLimit":-4},{"id":"d","name":"a"},null],
             "labels":[{"id":"l","name":null,"color":"x"}],
             "drawers":[{"id":"w","name":"","startDate":"2026-02-02","endDate":"2026-01-01"},null],
             "members":[{"id":"m","displayName":"","username":null,"roles":["Admin"],"placeholder":false}],
             "tasks":[
               {"id":"t","drawerId":"drw_1","number":-1,"columnId":"nowhere","title":null,"priority":"SOON","startDate":"2026-13-45","endDate":"tomorrow","assigneeIds":["m","mem_1",null],
                "labelIds":["l","l","lbl_1"],"blockedBy":["t","%s","u"],"createdAt":"+999999999-12-31T23:59:59Z","customFields":{"x":"y"},"watcherIds":["m"],
                "attachments":[{"url":"javascript:alert(1)"},{"fileId":"file_1"},{"fileId":"f"}],
                "comments":[{"id":"a","authorId":"mem_1","body":"hi","parentId":"zz","mentions":["mem_1"],"reactions":{"👍":["m","m","mem_1"],"":["m"]}},{"body":" "}],
                "checklistItems":[{"text":null,"done":null}]},
               {"id":"u","number":7,"title":"%s"},{"id":"v","number":7,"title":"dup"}],
             "events":[{"startsAt":"never"},{"id":"e","title":"E","startsAt":"2026-01-01T00:00:00+02:00","endsAt":"2020-01-01T00:00:00Z","recurrence":"FREQ=EVIL","attendeeIds":["m","m"],"rsvps":{"m":"MAYBE"}}],
             "blackboards":[{"id":"b","main":true,"bounds":{"minRow":0,"maxRow":2000000000,"minCol":0,"maxCol":3},"elements":[
               {"attachmentType":"NONE","text":"one","row":0,"col":0,"width":2,"height":2},
               {"attachmentType":"NONE","text":"over it","row":1,"col":1},
               {"attachmentType":"NONE","text":"outside","row":2147483647,"col":2147483647,"width":2147483647},
               {"attachmentType":"LINK","link":{"url":"ref:TASK:1"}},{"attachmentType":"LINK","link":{"url":"javascript:alert(1)"}},
               {"attachmentType":"IMAGE","imageUrl":"/uploads/blackboard/1.png"},{"attachmentType":"IMAGE","imageFileId":"f"},
               {"attachmentType":"TASK_REFERENCE","reference":{"type":"TASK","id":"%s"}},
               {"attachmentType":"BLACKBOARD_REFERENCE","reference":{"id":"b"}},{"attachmentType":"OTHER_A"}]}],
             "themes":[{"name":"Fake","packageFileId":"f"},{"name":"Gone","packageFileId":"thm_1"},null],
             "files":[{"id":"f","name":"../../etc/passwd","mimeType":"text/html\\r\\nX: y","size":3,"data":"PGI+"},7]}
            """.formatted("N".repeat(5000), foreignTask, "T".repeat(4000), foreignTask));
        JsonNode done = importFile(anaKey, group, file, Map.of());
        String copy = done.get("projectId").asText();
        assertThat(done.get("warnings")).isNotEmpty();
        ObjectNode back = export(anaKey, copy);
        String text = back.toString();
        assertThat(text).doesNotContain("javascript:").doesNotContain("ref:TASK").doesNotContain("evil").doesNotContain("NOT_A_PERMISSION")
                .doesNotContain("url(x)").doesNotContain(foreignTask + "\"");
        assertThat(back.get("tasks")).hasSize(3);
        assertThat(back.at("/tasks/0/blockedBy")).hasSize(1);
        assertThat(List.of(back.at("/tasks/0/number").asInt(), back.at("/tasks/1/number").asInt(), back.at("/tasks/2/number").asInt())).doesNotHaveDuplicates().contains(7);
        assertThat(back.get("events")).hasSize(1);
        assertThat(back.get("themes")).isEmpty();
        assertThat(back.at("/blackboards/0/elements")).hasSize(4);
        assertThat(member(anaKey, copy, "Unknown").get("roleIds")).isEmpty();
        for (JsonNode f : back.get("files")) assertThat(f.get("name").asText()).doesNotContain("/");
        for (JsonNode m : back.get("members")) assertThat(m.get("roles").toString()).doesNotContain("Boss");

        for (String bad : List.of("not json", "[]", "{}", "{\"format\":\"ourkanban/v9\"}", "{\"format\":\"ourkanban/v2\",\"tasks\":{\"a\":1}}",
                "{\"format\":\"ourkanban/v2\",\"tasks\":[", "{\"format\":\"ourkanban/v2\",\"files\":[{\"data\":\"***\"}]}", "[".repeat(100_000))) {
            Res r = call(anaKey, "POST", "/v1/workgroups/" + group + "/imports", Map.of("fileId", upload(anaKey, bad), "source", "OURKANBAN"));
            assertThat(r.status()).as(bad.substring(0, Math.min(60, bad.length())) + " " + r.body()).isIn(422, 202);
            if (r.status() == 202) assertThat(finish(anaKey, r).get("status").asText()).isEqualTo("FAILED");
        }
        for (String source : List.of("TRELLO", "CSV")) {
            assertThat(call(anaKey, "POST", "/v1/workgroups/" + group + "/imports", Map.of("fileId", upload(anaKey, "{\"lists\":[7]}"), "source", source)).status()).isEqualTo(422);
        }
    }

    @Test
    void exportsFromTheFirstVersionStillWork() throws Exception {
        String v1 = """
            {"format":"ourkanban/v1","project":{"id":"prj_1","name":"Old","structure":{"columns":[],"settings":{}}},
             "columns":[{"id":"col_1","name":"Only","isDone":false}],"labels":[],
             "members":[{"id":"mem_1","displayName":"Eva","user":{"id":"usr_1","username":"eva"}}],
             "tasks":[{"id":"tsk_1","number":4,"title":"T","columnId":"col_1","authorId":"mem_1","assigneeIds":["mem_1"],"labelIds":[],"checklistItems":[],"comments":[]}],
             "events":[],"blackboard":{"id":"bb_1","bounds":{"minRow":0,"maxRow":5,"minCol":0,"maxCol":5},"elements":[{"attachmentType":"NONE","text":"x","row":0,"col":0,"width":1,"height":1}]}}
            """;
        String copy = importFile(anaKey, groupOf(anaKey, prj), v1, Map.of()).get("projectId").asText();
        assertThat(get(anaKey, copy, "/tasks").body().at("/data/0/authorId").asText()).isEqualTo(memberId(anaKey, copy, "Eva"));
        assertThat(get(anaKey, copy, "/blackboard/elements").body().get("data")).hasSize(1);
    }

    @Test
    void tasksFromOtherAppsKeepTheirColumns() throws Exception {
        String group = groupOf(anaKey, prj);
        String trello = "{\"name\":\"Board\",\"lists\":[{\"id\":\"1\",\"name\":\"Todo\"},{\"id\":\"2\",\"name\":\"Old\",\"closed\":true}],\"labels\":[{\"id\":\"9\",\"name\":\"\",\"color\":\"red\"}],"
                + "\"checklists\":[{\"idCard\":\"c\",\"checkItems\":[{\"name\":\"x\",\"state\":\"complete\"}]}],\"cards\":[{\"id\":\"c\",\"name\":\"Card\",\"desc\":\"d\",\"idList\":\"1\",\"due\":\"2026-01-05T10:00:00.000Z\",\"idLabels\":[\"9\"]}]}";
        for (var file : Map.of("TRELLO", trello, "CSV", "title,column,endDate,labels\nCard,Todo,2026-01-05,red\n").entrySet()) {
            JsonNode r = result(anaKey, call(anaKey, "POST", "/v1/workgroups/" + group + "/imports", Map.of("fileId", upload(anaKey, file.getValue()), "source", file.getKey())));
            String copy = r.get("projectId").asText();
            JsonNode task = get(anaKey, copy, "/tasks").body().at("/data/0");
            assertThat(task.get("title").asText()).isEqualTo("Card");
            assertThat(task.get("endDate").asText()).isEqualTo("2026-01-05");
            assertThat(task.get("labelIds")).hasSize(1);
            assertThat(task.get("authorId").asText()).isEqualTo(memberId(anaKey, copy, ana.getUsername()));
            assertThat(get(anaKey, copy, "/columns").body().get("data")).hasSize(1);
        }
    }

    @Test
    void aCopyCanKeepThePeople() throws Exception {
        fill();
        String mine = result(anaKey, post(anaKey, prj, "/duplicate", Map.of("name", "Mine"))).get("projectId").asText();
        JsonNode task = named(get(anaKey, mine, "/tasks").body().get("data"), "title", "Build rocket");
        assertThat(task.get("authorId").asText()).isEqualTo(memberId(anaKey, mine, ana.getUsername()));
        assertThat(task.get("assigneeIds")).isEmpty();
        assertThat(export(anaKey, mine).get("files")).hasSize(5); // an attachment, an image, a PDF and two themes

        String ours = result(anaKey, post(anaKey, prj, "/duplicate", Map.of("name", "Ours", "include", List.of("tasks", "members")))).get("projectId").asText();
        task = named(get(anaKey, ours, "/tasks").body().get("data"), "title", "Build rocket");
        assertThat(task.get("authorId").asText()).isEqualTo(memberId(anaKey, ours, ben.getUsername()));
        assertThat(get(anaKey, ours, "/events").body().get("data")).isEmpty();
        assertThat(get(anaKey, ours, "/labels").body().get("data")).isEmpty();
    }

    @Test
    void exportsBelongToWhoeverMadeThemForADay() throws Exception {
        JsonNode r = result(anaKey, post(anaKey, prj, "/exports", Map.of("format", "JSON")));
        String fileId = r.get("fileId").asText();
        assertThat(r.at("/file/expiresAt").isNull()).isFalse();
        assertThat(call(benKey, "GET", "/v1/files/" + fileId, null).status()).isEqualTo(404);
        assertThat(get(anaKey, prj, "/files").body().get("data")).isEmpty();
        for (String format : List.of("CSV", "ICS")) result(anaKey, post(anaKey, prj, "/exports", Map.of("format", format)));
        assertThat(call(anaKey, "POST", "/v1/projects/" + prj + "/exports", Map.of("format", "JSON", "include", List.of("secrets"))).status()).isEqualTo(422);

        StoredFile f = files.findById(Long.parseLong(fileId.substring(fileId.indexOf('_') + 1))).orElseThrow();
        assertThat(Files.exists(fileStore.path(f))).isTrue();
        tx.executeWithoutResult(s -> fileStore.purgeTemporary(Instant.now().plus(23, ChronoUnit.HOURS)));
        assertThat(files.existsById(f.id)).isTrue();
        // Only the newest few are kept.
        for (int i = 0; i < 6; i++) upload(anaKey, "{}");
        assertThat(files.existsById(f.id)).isFalse();
        assertThat(Files.exists(fileStore.path(f))).isFalse();
        tx.executeWithoutResult(s -> fileStore.purgeTemporary(Instant.now().plus(25, ChronoUnit.HOURS)));
        assertThat(files.findByOwnerUserIdAndExpiresAtNotNullOrderByIdDesc(ana.getId())).isEmpty();
    }

    @Test
    void thePersonalSpaceCanBeArrangedThroughTheApi() throws Exception {
        Res space = ok(call(anaKey, "GET", "/v1/me/personal-space", null));
        assertThat(space.body().get("layout").isNull()).isTrue();
        JsonNode cols = named(space.body().get("projects"), "id", prj).get("columns");
        String todo = cols.at("/0/id").asText(), doing = cols.at("/1/id").asText();
        Res saved = ok(call(anaKey, "PUT", "/v1/me/personal-space/layout",
                Map.of("lanes", List.of(Map.of("name", "Now", "columnIds", List.of(todo, "col_999999"))), "hiddenColumnIds", List.of(doing))));
        assertThat(saved.body().at("/layout/lanes/0/columnIds")).hasSize(1);
        assertThat(saved.body().at("/layout/hiddenColumnIds/0").asText()).isEqualTo(doing);
        assertThat(call(anaKey, "PUT", "/v1/me/personal-space/layout", Map.of("lanes", List.of())).status()).isEqualTo(422);
        ok(call(anaKey, "DELETE", "/v1/me/personal-space/layout", null));
        assertThat(ok(call(anaKey, "GET", "/v1/me/personal-space", null)).body().get("layout").isNull()).isTrue();
    }
}
