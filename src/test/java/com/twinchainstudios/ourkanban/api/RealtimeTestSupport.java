package com.twinchainstudios.ourkanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.CompositeMessageConverter;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Base for tests that listen to live changes over a real WebSocket connection. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class RealtimeTestSupport extends ApiTestSupport {

    @LocalServerPort int port;

    protected StompSession connect(String jwt) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new CompositeMessageConverter(List.of(new StringMessageConverter(), new MappingJackson2MessageConverter())));
        StompHeaders headers = new StompHeaders();
        headers.add("Authorization", jwt);
        return client.connectAsync("ws://localhost:" + port + "/ws/websocket", new WebSocketHttpHeaders(), headers,
                new StompSessionHandlerAdapter() {}).get(10, TimeUnit.SECONDS);
    }

    protected BlockingQueue<JsonNode> listen(StompSession session, String topic) throws Exception {
        return listen(session, topic, JsonNode.class);
    }

    protected <T> BlockingQueue<T> listen(StompSession session, String topic, Class<T> type) throws Exception {
        BlockingQueue<T> queue = new LinkedBlockingQueue<>();
        session.subscribe(topic, new StompFrameHandler() {
            @Override public Type getPayloadType(StompHeaders headers) { return type; }
            @Override public void handleFrame(StompHeaders headers, Object payload) { queue.add(type.cast(payload)); }
        });
        Thread.sleep(300); // the simple broker sends no receipts
        return queue;
    }

    protected static JsonNode next(BlockingQueue<JsonNode> queue) throws Exception {
        JsonNode n = queue.poll(5, TimeUnit.SECONDS);
        assertThat(n).as("a live message").isNotNull();
        return n;
    }
}
