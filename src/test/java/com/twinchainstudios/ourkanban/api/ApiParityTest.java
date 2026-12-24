package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.RequireScope;
import com.twinchainstudios.ourkanban.api.core.Scopes;
import com.twinchainstudios.ourkanban.api.web.MetaController;
import com.twinchainstudios.ourkanban.model.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.MethodParameter;
import org.springframework.core.io.ClassPathResource;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.InputStream;
import java.util.*;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the web app, the API, the MCP tools and the docs saying the same. If one of these fails
 * after adding something, the fix is to add it to the others: see CLAUDE.md.
 */
class ApiParityTest extends ApiTestSupport {

    /** What the web app calls outside /v1, and the operations that do the same in the API. */
    private static final Map<String, List<String>> WEB = new TreeMap<>();
    /** What makes no sense outside a browser, and why. */
    private static final Map<String, String> WEB_ONLY = new TreeMap<>();

    static {
        web("GET /auth/me", "getMe");
        web("PATCH /auth/username", "updateMe");
        web("PATCH /auth/password", "changePassword");
        web("POST /auth/profile-picture", "uploadAvatar");
        web("DELETE /auth/profile-picture", "deleteAvatar");
        web("GET /users/search", "searchUsers");
        web("GET /workgroups/mine", "listWorkGroups");
        web("POST /workgroups", "createWorkGroup");
        web("DELETE /workgroups/{id}/leave", "leaveWorkGroup");
        web("DELETE /workgroups/{id}/members/{userId}", "removeWorkGroupMember");
        web("GET /join/mine", "listMyInvitations");
        web("GET /join/{workGroupId}", "listWorkGroupInvitations");
        web("POST /join", "createInvitation");
        web("DELETE /join", "revokeInvitation");
        web("PATCH /join/accept/{workGroupId}", "acceptInvitation");
        web("PATCH /join/decline/{workGroupId}", "declineInvitation");
        web("POST /workgroups/{workGroupId}/projects", "createProject");
        web("DELETE /projects/{projectId}", "deleteProject");
        web("PATCH /projects/{projectId}", "updateProject");
        web("GET /projects/{projectId}", "getProject", "listTasks");
        web("GET /projects/{projectId}/details", "getProjectSnapshot");
        web("GET /projects/{projectId}/members", "listMembers");
        web("PATCH /projects/{projectId}/members/{memberId}/display-name", "updateMember");
        web("GET /projects/{projectId}/calendar", "getCalendar");
        web("GET /projects/{projectId}/columns", "listColumns");
        web("POST /projects/{projectId}/columns", "createColumn");
        web("POST /projects/{projectId}/columns/order", "reorderColumns");
        web("DELETE /projects/{projectId}/columns/{columnIndex}", "deleteColumn");
        web("GET /projects/{projectId}/drawers", "listDrawers");
        web("POST /projects/{projectId}/drawers", "createDrawer");
        web("PUT /projects/{projectId}/drawers/{drawerId}", "updateDrawer");
        web("POST /projects/{projectId}/drawers/order", "reorderDrawers");
        web("DELETE /projects/{projectId}/drawers/{drawerId}", "deleteDrawer");
        web("GET /personal-space", "getPersonalSpace");
        web("GET /personal-space/details", "getPersonalSpace", "listMyTasks", "listTasks");
        web("POST /personal-space/layout", "updatePersonalSpaceLayout");
        web("DELETE /personal-space/layout", "resetPersonalSpaceLayout");
        web("GET /projects/{projectId}/blackboards", "listBlackboards");
        web("POST /projects/{projectId}/blackboards", "createBlackboard");
        web("POST /projects/{projectId}/blackboards/order", "reorderBlackboards");
        web("POST /projects/{projectId}/blackboards/{boardId}/shelf/order", "reorderShelf");
        web("PATCH /projects/{projectId}/blackboards/{boardId}", "updateBlackboard");
        web("POST /projects/{projectId}/blackboards/{boardId}/main", "updateBlackboard");
        web("DELETE /projects/{projectId}/blackboards/{boardId}", "deleteBlackboard");
        web("GET /projects/{projectId}/blackboard", "getBlackboard");
        web("GET /projects/{projectId}/blackboards/{boardId}", "getBlackboardById");
        web("POST /projects/{projectId}/blackboard/elements", "createElement");
        web("POST /projects/{projectId}/blackboards/{boardId}/elements", "createBlackboardElement");
        web("PATCH /projects/{projectId}/blackboard/elements/{elementId}/geometry", "updateElement");
        web("PATCH /projects/{projectId}/blackboard/elements/{elementId}/content", "updateElement");
        web("PATCH /projects/{projectId}/blackboard/elements/{elementId}/link", "updateElement");
        web("POST /projects/{projectId}/blackboard/elements/{elementId}/image", "createUpload", "updateElement");
        web("POST /projects/{projectId}/blackboard/elements/{elementId}/pdf", "createUpload", "updateElement");
        web("PATCH /projects/{projectId}/blackboard/elements/{elementId}/unstage", "unstageElement");
        web("DELETE /projects/{projectId}/blackboard/elements/{elementId}", "deleteElement");
        web("POST /projects/{projectId}/blackboard/rows/{edge}", "resizeBlackboard");
        web("POST /projects/{projectId}/blackboards/{boardId}/rows/{edge}", "resizeBlackboardById");
        web("POST /projects/{projectId}/blackboard/columns/{edge}", "resizeBlackboard");
        web("POST /projects/{projectId}/blackboards/{boardId}/columns/{edge}", "resizeBlackboardById");
        web("POST /projects/{projectId}/blackboard/shrink-to-fit", "shrinkBlackboard");
        web("POST /projects/{projectId}/blackboards/{boardId}/shrink-to-fit", "shrinkBlackboardById");
        web("GET /projects/{projectId}/blackboard/link-preview", "getLinkPreview");
        web("MESSAGE /board", "createTask", "updateTask", "moveTask", "deleteTask", "createEvent", "updateEvent", "deleteEvent");

        WEB_ONLY.put("GET /", "home page");
        WEB_ONLY.put("POST /auth/register", "signing up needs a person");
        WEB_ONLY.put("POST /auth/login", "signing in; the API uses keys and OAuth");
        WEB_ONLY.put("POST /auth/login/google", "signing in; the API uses keys and OAuth");
        WEB_ONLY.put("GET /auth/verify-email", "link in an email");
        WEB_ONLY.put("POST /auth/resend-verification", "part of signing up");
        WEB_ONLY.put("POST /auth/profile-picture/from-google", "needs the Google sign-in window");
        WEB_ONLY.put("MESSAGE /blackboard", "live pointers and drags, never saved");
    }

    /** Endpoints of the API that are not operations of the reference. The "OAuth" guide describes the first ones. */
    private static final Set<String> UNDOCUMENTED = Set.of(
            "POST /oauth/register", "GET /oauth/authorize", "POST /oauth/authorize", "POST /oauth/token", "POST /oauth/revoke",
            "GET /mcp");

    /** The spec shows the scope the caller needs, but these also accept a signed address or their own token. */
    private static final Set<String> SIGNED = Set.of("downloadFile", "downloadTheme", "getIcsFeed");

    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapping;
    @Autowired org.springframework.context.ApplicationContext context;

    private static void web(String endpoint, String... operations) {
        WEB.put(endpoint, List.of(operations));
    }

    private JsonNode spec() throws Exception {
        try (InputStream in = new ClassPathResource("api/openapi.json").getInputStream()) {
            return json.readTree(in);
        }
    }

    /** By "METHOD /path", with the names of path variables left out because they can differ. */
    private Map<String, JsonNode> operations() throws Exception {
        Map<String, JsonNode> out = new TreeMap<>();
        spec().get("paths").fields().forEachRemaining(p -> p.getValue().fields()
                .forEachRemaining(m -> out.put(m.getKey().toUpperCase() + " " + anonymous(p.getKey()), m.getValue())));
        return out;
    }

    private static String anonymous(String path) {
        String p = path.replaceAll("\\{[^}]*}", "{}");
        return p.length() > 1 && p.endsWith("/") ? p.substring(0, p.length() - 1) : p.isEmpty() ? "/" : p;
    }

    private void endpoints(boolean api, BiConsumer<String, HandlerMethod> each) {
        mapping.getHandlerMethods().forEach((info, handler) -> {
            if (!handler.getBeanType().getName().startsWith("com.twinchainstudios.")) return;
            for (String pattern : info.getPatternValues()) {
                boolean v1 = pattern.equals("/v1") || pattern.startsWith("/v1/");
                if (v1 != api || pattern.endsWith("/**") || pattern.startsWith("/.well-known")) continue;
                for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                    each.accept(method + " " + (v1 ? pattern.substring(3) : pattern), handler);
                }
            }
        });
    }

    @Test
    void everythingTheWebAppDoesIsInTheApi() throws Exception {
        Set<String> found = new TreeSet<>();
        endpoints(false, (endpoint, handler) -> found.add(endpoint));
        for (Object bean : context.getBeansWithAnnotation(org.springframework.stereotype.Controller.class).values()) {
            for (var method : org.springframework.util.ClassUtils.getUserClass(bean).getDeclaredMethods()) {
                MessageMapping m = method.getAnnotation(MessageMapping.class);
                if (m != null) for (String path : m.value()) found.add("MESSAGE " + path);
            }
        }
        Set<String> known = new TreeSet<>(WEB.keySet());
        known.addAll(WEB_ONLY.keySet());
        assertThat(found).as("Web endpoints and their counterparts in this test").isEqualTo(known);

        Set<String> ids = new HashSet<>();
        operations().values().forEach(o -> ids.add(o.path("operationId").asText()));
        WEB.forEach((endpoint, operations) -> assertThat(ids).as(endpoint).containsAll(operations));
    }

    @Test
    void theDocsDescribeEveryEndpointAsItIs() throws Exception {
        Map<String, JsonNode> operations = operations();
        List<String> problems = new ArrayList<>();
        Set<String> served = new HashSet<>();
        endpoints(true, (endpoint, handler) -> {
            if (UNDOCUMENTED.contains(endpoint)) return;
            String key = endpoint.substring(0, endpoint.indexOf(' ') + 1) + anonymous(endpoint.substring(endpoint.indexOf(' ') + 1));
            served.add(key);
            JsonNode op = operations.get(key);
            if (op == null) {
                problems.add(endpoint + " is not in the docs");
                return;
            }
            String id = op.path("operationId").asText();
            RequireScope scope = handler.getMethodAnnotation(RequireScope.class);
            String documented = op.path("security").path(0).path("bearer").path(0).asText("public");
            if (scope != null && !SIGNED.contains(id) && !scope.value().equals(documented)) {
                problems.add(id + " needs the scope " + scope.value() + ", not " + documented);
            }
            Set<String> params = new HashSet<>();
            op.path("parameters").forEach(p -> params.add(p.path("name").asText()));
            boolean form = Arrays.stream(handler.getMethodParameters()).anyMatch(p -> MultipartFile.class.isAssignableFrom(p.getParameterType()));
            for (MethodParameter p : handler.getMethodParameters()) {
                if (p.hasParameterAnnotation(RequestBody.class) && op.at("/requestBody/content/application~1json/schema/properties").isEmpty() && !id.equals("mcpEndpoint")) {
                    problems.add(id + " takes a body whose fields are not documented, so its MCP tool can't send them");
                }
                RequestParam q = p.getParameterAnnotation(RequestParam.class);
                if (q == null || form) continue;
                p.initParameterNameDiscovery(new org.springframework.core.DefaultParameterNameDiscoverer());
                String name = q.value().isEmpty() ? p.getParameterName() : q.value();
                if (!params.contains(name)) problems.add(id + " takes ?" + name + ", which is not documented");
            }
        });
        operations.forEach((key, op) -> {
            if (!served.contains(key)) problems.add(op.path("operationId").asText() + " is documented but does not exist");
        });
        assertThat(problems).isEmpty();
    }

    @Test
    void versionsAndCopiesMatch() throws Exception {
        assertThat(spec().at("/info/version").asText()).isEqualTo(MetaController.VERSION);
        assertThat(call(null, "GET", "/v1/changelog", null).str("/data/0/version")).isEqualTo(MetaController.VERSION);
        assertThat(json.readTree(new java.io.File("docs/api/openapi.json"))).isEqualTo(spec());
    }

    @Test
    void everyOperationThatFitsIsATool() throws Exception {
        User u = user("parity");
        JsonNode tools = call(jwt(u), "POST", "/v1/mcp", Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list")).body().at("/result/tools");
        Set<String> names = new TreeSet<>();
        tools.forEach(t -> names.add(t.get("name").asText()));
        Set<String> missing = new TreeSet<>();
        operations().values().forEach(o -> { if (!names.contains(o.path("operationId").asText())) missing.add(o.path("operationId").asText()); });
        // The protocol itself, streams, and binary bodies or answers, which have a tool that gives a link or an id.
        assertThat(missing).containsExactlyInAnyOrder("mcpEndpoint", "batch", "streamEvents", "getOpenApi", "getIcsFeed",
                "downloadFile", "uploadToLink", "uploadImportFile", "getThemeContent", "downloadTheme");
    }

    /** The one exception to parity, decided by the project's owner. Do not shorten this list to make the connector do more. */
    @Test
    void connectedAppsCannotDoTheseOnPurpose() throws Exception {
        Set<String> app = Scopes.expandForApp(List.of("read", "write"));
        Set<String> refused = new TreeSet<>();
        operations().values().forEach(o -> {
            String scope = o.path("security").path(0).path("bearer").path(0).asText("public");
            if (!Scopes.satisfies(app, scope)) refused.add(o.path("operationId").asText());
        });
        assertThat(refused).containsExactlyInAnyOrder(
                "deleteProject", "moveProject", "deleteWorkGroup", "transferWorkGroup",
                "updateMe", "changePassword", "uploadAvatar", "deleteAvatar", "updatePreferences", "revokeAllSessions", "deleteMe", "cancelAccountDeletion",
                "listApiKeys", "createApiKey", "getApiKey", "updateApiKey", "rotateApiKey", "revokeApiKey", "getApiKeyUsage",
                "listOAuthGrants", "revokeOAuthGrant",
                "listWebhooks", "createWebhook", "getWebhook", "updateWebhook", "deleteWebhook", "rotateWebhookSecret", "pingWebhook",
                "listDeliveries", "redeliver");
    }
}
