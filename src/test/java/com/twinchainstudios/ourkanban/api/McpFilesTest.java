package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.model.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Sending files and editing things through the MCP server, as a connector does. */
class McpFilesTest extends ApiTestSupport {

    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");

    private JsonNode raw(String auth, String tool, Map<String, ?> args) throws Exception {
        return call(auth, "POST", "/v1/mcp", Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/call",
                "params", Map.of("name", tool, "arguments", args))).body().get("result");
    }

    private JsonNode tool(String auth, String tool, Map<String, ?> args) throws Exception {
        JsonNode r = raw(auth, tool, args);
        assertThat(r.get("isError").asBoolean()).as(r.toString()).isFalse();
        return r.path("structuredContent");
    }

    private Res send(String uploadUrl, byte[] bytes) throws Exception {
        MockHttpServletResponse r = mvc.perform(put(uploadUrl.replaceFirst("^https?://[^/]+/api", "")).content(bytes)).andReturn().getResponse();
        return new Res(r.getStatus(), json.readTree(r.getContentAsString()), null);
    }

    private static byte[] theme() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("theme.css"));
            z.write("body{background:url(bat.png)}".getBytes());
            z.putNextEntry(new ZipEntry("bat.png"));
            z.write(PNG);
        }
        return out.toByteArray();
    }

    @Test
    void aThemeWithImagesIsUploadedAndDownloaded() throws Exception {
        User u = user("mcpf");
        String auth = key(u, "write");
        String prj = project(jwt(u), "Files");
        JsonNode link = tool(auth, "createUpload", Map.of("name", "xmas.zip"));
        assertThat(link.get("uploadUrl").asText()).startsWith("http://localhost:5173/api/v1/files/uploads/");

        Res file = send(link.get("uploadUrl").asText(), theme());
        assertThat(file.status()).as(file.body().toString()).isEqualTo(201);
        assertThat(file.str("/mimeType")).isEqualTo("application/zip");
        assertThat(send(link.get("uploadUrl").asText(), theme()).str("/code")).isEqualTo("invalid_upload_link");

        JsonNode theme = tool(auth, "createTheme", Map.of("projectId", prj, "fileId", file.str("/id"), "name", "Xmas"));
        assertThat(theme.get("active").asBoolean()).isTrue();
        String download = theme.get("downloadUrl").asText().replaceFirst("^/api", "");
        MockHttpServletResponse zip = mvc.perform(get(java.net.URI.create(download))).andReturn().getResponse();
        assertThat(zip.getStatus()).isEqualTo(200);
        assertThat(new ZipInputStream(new java.io.ByteArrayInputStream(zip.getContentAsByteArray())).getNextEntry()).isNotNull();
        assertThat(mvc.perform(get(java.net.URI.create(download + "0"))).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(java.net.URI.create(download.replaceFirst("\\?.*", "")))).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void uploadsAreMadeAsWhoeverAskedForTheLink() throws Exception {
        User u = user("mcpa");
        String auth = key(u, "write");
        String prj = project(jwt(u), "Attach");
        String task = tool(auth, "createTask", Map.of("projectId", prj, "title", "t")).get("id").asText();
        String url = tool(auth, "createUpload", Map.of("name", "a.png", "projectId", prj)).get("uploadUrl").asText();
        Res file = send(url, PNG);
        assertThat(file.str("/projectId")).isEqualTo(prj);
        tool(auth, "attachToTask", Map.of("projectId", prj, "taskId", task, "fileId", file.str("/id")));
        Res log = call(jwt(u), "GET", "/v1/projects/" + prj + "/activity?event=file.uploaded", null);
        assertThat(log.str("/data/0/actor/type")).isEqualTo("API_KEY");
        assertThat(log.str("/data/0/actor/username")).isEqualTo(u.getUsername());

        assertThat(tool(auth, "createBlackboardElement", Map.of("projectId", prj, "blackboardId",
                tool(auth, "listBlackboards", Map.of("projectId", prj)).at("/data/0/id").asText(),
                "type", "IMAGE", "attachmentType", "IMAGE", "fileId", file.str("/id"))).get("id").asText()).startsWith("el");
        assertThat(raw(key(user("other"), "write"), "createUpload", Map.of("name", "a.png", "projectId", prj)).get("isError").asBoolean()).isTrue();
        assertThat(raw(key(u, "read"), "createUpload", Map.of("name", "a.png")).toString()).contains("insufficient_scope");
    }

    @Test
    void linksStopWorkingWithTheirKeyAndSurviveAFailedUpload() throws Exception {
        User u = user("mcpr");
        String auth = key(u, "write");
        String url = tool(auth, "createUpload", Map.of("name", "a.txt")).get("uploadUrl").asText();
        assertThat(send(url, new byte[0]).status()).isEqualTo(422);
        assertThat(send(url, "hello".getBytes()).status()).isEqualTo(201);

        String other = tool(auth, "createUpload", Map.of("name", "a.txt")).get("uploadUrl").asText();
        String keyId = call(auth, "GET", "/v1/auth/whoami", null).str("/apiKeyId");
        assertThat(call(jwt(u), "DELETE", "/v1/api-keys/" + keyId, null).status()).isEqualTo(204);
        assertThat(send(other, "hello".getBytes()).status()).isEqualTo(403);
        assertThat(send("/v1/files/uploads/made-up", "hello".getBytes()).status()).isEqualTo(403);
    }

    @Test
    void smallFilesFitInTheCall() throws Exception {
        String auth = key(user("mcps"), "write", "profile:write");
        JsonNode f = tool(auth, "uploadFile", Map.of("name", "dot.png", "content", Base64.getEncoder().encodeToString(PNG)));
        assertThat(f.get("mimeType").asText()).isEqualTo("image/png");
        assertThat(f.get("size").asInt()).isEqualTo(PNG.length);
        assertThat(raw(auth, "uploadFile", Map.of("name", "x", "content", "A")).toString()).contains("Base64");
        assertThat(tool(auth, "uploadAvatar", Map.of("fileId", f.get("id").asText())).toString()).contains(".jpg");
    }

    @Test
    void editingToolsChangeThings() throws Exception {
        User u = user("mcpe");
        String auth = key(u, "write");
        String prj = project(jwt(u), "Edit");
        String task = tool(auth, "createTask", Map.of("projectId", prj, "title", "before")).get("id").asText();
        Map<String, Object> patch = new HashMap<>(Map.of("projectId", prj, "taskId", task, "title", "after", "priority", "HIGH"));
        patch.put("endDate", null);
        JsonNode t = tool(auth, "updateTask", patch);
        assertThat(t.get("title").asText()).isEqualTo("after");
        assertThat(t.get("priority").asText()).isEqualTo("HIGH");

        String column = tool(auth, "listColumns", Map.of("projectId", prj)).at("/data/0/id").asText();
        assertThat(tool(auth, "updateColumn", Map.of("projectId", prj, "columnId", column, "name", "Ideas", "isDone", true)).get("name").asText()).isEqualTo("Ideas");
        tool(auth, "updatePersonalSpaceLayout", Map.of("lanes", java.util.List.of(Map.of("name", "Now", "columnIds", java.util.List.of(column)))));

        JsonNode refused = raw(auth, "updateTask", Map.of("projectId", prj, "taskId", task, "titel", "typo"));
        assertThat(refused.get("isError").asBoolean()).isTrue();
        assertThat(refused.toString()).contains("titel", "priority");
    }
}
