package com.twinchainstudios.ourkanban.controller.domain;

import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.dto.domain.websockets.BlackboardLiveMessage;
import com.twinchainstudios.ourkanban.service.domain.ProjectService;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

import java.time.Duration;
import java.util.Map;

/**
 * Relays unsaved blackboard activity (cursors, drags, typing) between the members of a
 * project. Nothing is stored: the saved change goes through the REST endpoints, which
 * validate it and announce it on /topic/projects/{id}/blackboards.
 */
@Controller
public class BlackboardLiveController {

    private static final int MAX_TEXT = 2000;
    private static final int MAX_CLIENT_ID = 64;
    private static final long MEMBERSHIP_CHECK_NANOS = Duration.ofSeconds(15).toNanos();

    private final ProjectService projectService;
    private final SimpMessagingTemplate stomp;

    public BlackboardLiveController(ProjectService projectService, SimpMessagingTemplate stomp) {
        this.projectService = projectService;
        this.stomp = stomp;
    }

    @MessageMapping("/blackboard")
    public void relay(BlackboardLiveMessage msg, SimpMessageHeaderAccessor headers) {
        if (!(headers.getUser() instanceof Authentication auth) || !(auth.getPrincipal() instanceof UserPrincipal user)) return;
        if (msg == null || msg.kind == null || msg.projectId == null || msg.clientId == null || msg.clientId.length() > MAX_CLIENT_ID) return;
        if (msg.text != null && msg.text.length() > MAX_TEXT) return;
        if (!isMember(msg.projectId, user.getId(), headers.getSessionAttributes())) return;
        msg.userId = user.getId();
        msg.username = user.getUsername();
        stomp.convertAndSend("/topic/projects/" + msg.projectId + "/blackboards/live", msg);
    }

    /** Cursor messages arrive many times a second, so a positive answer is reused for a few seconds. */
    private boolean isMember(Long projectId, Long userId, Map<String, Object> session) {
        String key = "blackboard.member." + projectId;
        if (session != null && session.get(key) instanceof Long checkedAt && System.nanoTime() - checkedAt < MEMBERSHIP_CHECK_NANOS) return true;
        try {
            projectService.getProjectAndVerifyMembership(projectId, userId);
        } catch (RuntimeException notAMember) {
            if (session != null) session.remove(key);
            return false;
        }
        if (session != null) session.put(key, System.nanoTime());
        return true;
    }
}
