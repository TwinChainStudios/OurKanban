package com.twinchainstudios.ourkanban.service.auth;

import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.service.domain.ProjectService;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Authenticates and authorizes every inbound STOMP frame.
 *
 * CONNECT   must carry a valid "Authorization: Bearer <jwt>" native header.
 * SUBSCRIBE is only allowed to the caller's own /user queues, to their own /topic/users/{id}/personal-space or to
 *           /topic/projects/{id}/(tasks|columns|drawers|events|theme|blackboards|blackboards/live) for projects the caller belongs to.
 * SEND      is only allowed to /app destinations by an authenticated session.
 */
@Component
public class JwtChannelInterceptor implements ChannelInterceptor {

    private static final Pattern PROJECT_TOPIC = Pattern.compile("^/topic/projects/(\\d+)/(tasks|columns|drawers|events|theme|blackboards|blackboards/live)$");

    private static final Pattern USER_TOPIC = Pattern.compile("^/topic/users/(\\d+)/personal-space$");

    private final TokenAuthenticator tokenAuthenticator;
    private final ProjectService projectService;

    public JwtChannelInterceptor(TokenAuthenticator tokenAuthenticator, ProjectService projectService) {
        this.tokenAuthenticator = tokenAuthenticator;
        this.projectService = projectService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        switch (accessor.getCommand()) {
            case CONNECT -> {
                Authentication auth = tokenAuthenticator
                        .authenticateHeader(accessor.getFirstNativeHeader("Authorization"))
                        .orElseThrow(() -> new AccessDeniedException("Missing or invalid token"));
                accessor.setUser(auth);
            }
            case SUBSCRIBE -> authorizeSubscribe(accessor);
            case SEND -> {
                requireUser(accessor);
                String destination = accessor.getDestination();
                if (destination == null || !destination.startsWith("/app/")) {
                    throw new AccessDeniedException("Destination not allowed");
                }
            }
            default -> { }
        }
        return message;
    }

    private void authorizeSubscribe(StompHeaderAccessor accessor) {
        UserPrincipal user = requireUser(accessor);
        String destination = accessor.getDestination();
        if (destination == null) {
            throw new AccessDeniedException("Destination required");
        }
        if (destination.startsWith("/user/")) {
            return; // Spring resolves /user/... to the caller's own session queues.
        }
        Matcher own = USER_TOPIC.matcher(destination);
        if (own.matches() && own.group(1).equals(String.valueOf(user.getId()))) {
            return;
        }
        Matcher m = PROJECT_TOPIC.matcher(destination);
        if (!m.matches()) {
            throw new AccessDeniedException("Destination not allowed");
        }
        try {
            projectService.getProjectAndVerifyMembership(Long.valueOf(m.group(1)), user.getId());
        } catch (RuntimeException e) {
            throw new AccessDeniedException("Not a member of this project");
        }
    }

    private UserPrincipal requireUser(StompHeaderAccessor accessor) {
        if (accessor.getUser() instanceof Authentication auth
                && auth.getPrincipal() instanceof UserPrincipal principal) {
            return principal;
        }
        throw new AccessDeniedException("Not authenticated");
    }
}
