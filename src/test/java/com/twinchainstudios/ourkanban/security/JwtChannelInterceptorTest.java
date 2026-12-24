package com.twinchainstudios.ourkanban.security;

import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.service.auth.JwtChannelInterceptor;
import com.twinchainstudios.ourkanban.service.auth.JwtService;
import com.twinchainstudios.ourkanban.service.auth.TokenAuthenticator;
import com.twinchainstudios.ourkanban.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtChannelInterceptorTest extends IntegrationTest {

    @Autowired JwtChannelInterceptor interceptor;
    @Autowired JwtService jwtService;
    @Autowired TokenAuthenticator tokenAuthenticator;

    User alice, mallory;
    Long project;

    @BeforeEach
    void setUp() {
        alice = createUser("alice");
        mallory = createUser("mallory");
        project = createProject(alice, "Kanban");
    }

    private Message<byte[]> frame(StompCommand command, String destination, Authentication user, String authHeader) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        if (destination != null) accessor.setDestination(destination);
        if (user != null) accessor.setUser(user);
        if (authHeader != null) accessor.addNativeHeader("Authorization", authHeader);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private Authentication login(User user) {
        return tokenAuthenticator.authenticate(jwtService.generateToken(user)).orElseThrow();
    }

    @Test
    void connectWithoutValidTokenIsRejected() {
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, null, null, null), null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, null, null, "Bearer junk"), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void connectWithValidTokenSetsTheUser() {
        Message<byte[]> msg = frame(StompCommand.CONNECT, null, null, "Bearer " + jwtService.generateToken(alice));
        interceptor.preSend(msg, null);
        assertThat(StompHeaderAccessor.wrap(msg).getUser()).isNotNull();
    }

    @Test
    void membersCanSubscribeToTheirProjectTopics() {
        assertThatCode(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/topic/projects/" + project + "/tasks", login(alice), null), null))
                .doesNotThrowAnyException();
        assertThatCode(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/user/queue/errors", login(alice), null), null))
                .doesNotThrowAnyException();
    }

    @Test
    void nonMembersAndAnonymousSessionsCannotSubscribe() {
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/topic/projects/" + project + "/tasks", login(mallory), null), null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/topic/projects/" + project + "/events", null, null), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void personalTopicsAreOnlyForTheirOwner() {
        String topic = "/topic/users/" + alice.getId() + "/personal-space";
        assertThatCode(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, topic, login(alice), null), null))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, topic, login(mallory), null), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void unknownTopicsAndNonAppSendsAreRejected() {
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/topic/everything", login(alice), null), null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SEND, "/topic/projects/" + project + "/tasks", login(alice), null), null))
                .isInstanceOf(AccessDeniedException.class);
    }
}
