package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.model.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Blackboard and column changes over a real WebSocket connection. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BlackboardRealtimeTest extends ApiTestSupport {

    @LocalServerPort int port;

    private StompSession connect(String jwt) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter());
        StompHeaders headers = new StompHeaders();
        headers.add("Authorization", jwt);
        return client.connectAsync("ws://localhost:" + port + "/ws/websocket", new WebSocketHttpHeaders(), headers,
                new StompSessionHandlerAdapter() {}).get(10, TimeUnit.SECONDS);
    }

    private BlockingQueue<JsonNode> listen(StompSession session, String topic) throws Exception {
        BlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();
        session.subscribe(topic, new StompFrameHandler() {
            @Override public Type getPayloadType(StompHeaders headers) { return JsonNode.class; }
            @Override public void handleFrame(StompHeaders headers, Object payload) { queue.add((JsonNode) payload); }
        });
        Thread.sleep(300); // the simple broker sends no receipts
        return queue;
    }

    private static JsonNode next(BlockingQueue<JsonNode> queue) throws Exception {
        JsonNode n = queue.poll(5, TimeUnit.SECONDS);
        assertThat(n).as("a live message").isNotNull();
        return n;
    }

    @Test
    void columnChangesReachOpenBoards() throws Exception {
        User eva = user("eva");
        String key = key(eva, "write", "admin"), web = jwt(eva);
        String prj = project(key, "Columns");
        String site = "/projects/" + prj.substring(4) + "/columns";
        JsonNode before = call(web, "GET", site, null).body();
        long a = before.at("/0/id").asLong(), b = before.at("/1/id").asLong(), c = before.at("/2/id").asLong();
        BlockingQueue<JsonNode> updates = listen(connect(web), "/topic" + site);

        assertThat(call(web, "POST", site + "/order", Map.of("ids", List.of(c, a, b))).status()).isEqualTo(204);
        assertThat(next(updates).findValuesAsText("id")).containsExactly("" + c, "" + a, "" + b);
        assertThat(call(web, "GET", site, null).body().at("/0/id").asLong()).isEqualTo(c);

        call(key, "PUT", "/v1/projects/" + prj + "/columns/order", Map.of("columnIds", List.of("col_" + a, "col_" + b, "col_" + c)));
        assertThat(next(updates).at("/0/id").asLong()).isEqualTo(a);
        call(web, "POST", site, Map.of("name", "Extra"));
        assertThat(next(updates).at("/3/name").asText()).isEqualTo("Extra");
        call(web, "DELETE", site + "/" + b, null);
        assertThat(next(updates)).hasSize(3);
    }

    @Test
    void savedChangesReachOpenBoards() throws Exception {
        User ana = user("ana");
        String key = key(ana, "write", "admin");
        String prj = project(key, "Live");
        String site = "/projects/" + prj.substring(4);
        call(key, "GET", "/v1/projects/" + prj + "/blackboard", null);
        BlockingQueue<JsonNode> updates = listen(connect(jwt(ana)), "/topic" + site + "/blackboards");

        // One change from the web app, one from the API: same channel, same shape.
        Res note = call(jwt(ana), "POST", site + "/blackboard/elements",
                Map.of("row", 0, "col", 0, "width", 1, "height", 1, "attachmentType", "NONE", "textContent", "hi"));
        JsonNode created = next(updates);
        assertThat(created.get("type").asText()).isEqualTo("ELEMENT_SAVED");
        assertThat(created.at("/element/textContent").asText()).isEqualTo("hi");
        String el = "/v1/projects/" + prj + "/blackboard/elements/el_" + note.body().get("id").asLong();
        call(key, "PATCH", el, Map.of("col", 3));
        JsonNode moved = next(updates);
        assertThat(moved.at("/element/col").asInt()).isEqualTo(3);
        assertThat(moved.at("/element/version").asLong()).isGreaterThan(created.at("/element/version").asLong());
        assertThat(moved.get("seq").asLong()).isGreaterThan(created.get("seq").asLong());

        call(key, "DELETE", el, null);
        assertThat(next(updates).get("type").asText()).isEqualTo("ELEMENT_DELETED");
        call(key, "POST", "/v1/projects/" + prj + "/blackboards", Map.of("name", "New"));
        JsonNode list = next(updates);
        assertThat(list.get("type").asText()).isEqualTo("BOARDS_CHANGED");
        assertThat(list.at("/boards/1/name").asText()).isEqualTo("New");

        String board = "/v1/projects/" + prj + "/blackboards/bb_" + list.at("/boards/1/id").asLong();
        assertThat(call(key, "DELETE", board + "?dryRun=true", null).body().at("/wouldDelete/elements").asInt()).isZero();
        assertThat(updates.poll(500, TimeUnit.MILLISECONDS)).as("a dry run is not announced").isNull();
        assertThat(call(key, "GET", board, null).status()).isEqualTo(200);
    }

    @Test
    void liveActivityIsRelayedToMembersOnlyAndCannotBeForged() throws Exception {
        User ana = user("ana"), eve = user("eve");
        String prj = project(key(ana, "write", "admin"), "Live2");
        long id = Long.parseLong(prj.substring(4));
        StompSession anaSession = connect(jwt(ana));
        BlockingQueue<JsonNode> live = listen(anaSession, "/topic/projects/" + id + "/blackboards/live");

        connect(jwt(eve)).send("/app/blackboard", Map.of("kind", "CURSOR", "projectId", id, "clientId", "e", "x", 1, "y", 1));
        anaSession.send("/app/blackboard", Map.of("kind", "TEXT", "projectId", id, "clientId", "a", "elementId", 7,
                "text", "typing", "username", "someone else"));
        JsonNode only = next(live);
        assertThat(only.get("clientId").asText()).isEqualTo("a");
        assertThat(only.get("username").asText()).isEqualTo(ana.getUsername());
        assertThat(live.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }
}
