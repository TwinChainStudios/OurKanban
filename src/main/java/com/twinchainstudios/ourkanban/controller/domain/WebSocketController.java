package com.twinchainstudios.ourkanban.controller.domain;

import com.twinchainstudios.ourkanban.dto.domain.websockets.BoardMessage;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventMessage;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskMessage;
import com.twinchainstudios.ourkanban.service.domain.websockets.EventService;
import com.twinchainstudios.ourkanban.service.domain.websockets.TaskService;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.core.Authentication;
import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;

import java.security.Principal;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

@Controller
public class WebSocketController {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(WebSocketController.class);

    private final TaskService taskService;
    private final EventService eventService;
    private final ObjectMapper objectMapper;
    private final SimpMessagingTemplate messagingTemplate;

    public WebSocketController(
            TaskService taskService, 
            EventService eventService, 
            SimpMessagingTemplate messagingTemplate, 
            ObjectMapper objectMapper) {
        this.taskService = taskService;
        this.eventService = eventService;
        this.messagingTemplate = messagingTemplate;
        this.objectMapper = objectMapper;
    }

    @MessageMapping("/board")
    public void onBoardMessage(BoardMessage msg, Principal principal, @Header("simpSessionId") String sessionId) {
        UserPrincipal userPrincipal = null;

        if (principal instanceof Authentication) {
            Object p = ((Authentication) principal).getPrincipal();
            if (p instanceof UserPrincipal) {
                userPrincipal = (UserPrincipal) p;
            }
        } else if (principal instanceof UserPrincipal) {
            userPrincipal = (UserPrincipal) principal;
        }

        if (userPrincipal == null) {
            return;
        }

        // Long userId = userPrincipal.getId();

        if (msg == null || msg.type == null) {
            return;
        }

        switch (msg.type) {
            case Task:
                try{
                    TaskMessage taskMessage = objectMapper.convertValue(msg.data, TaskMessage.class);
                    TaskDto taskDto = taskService.handleMessage(taskMessage, userPrincipal);

                    if (taskDto != null && taskDto.projectId != null) {
                        // Se envía al topic de tasks que escucha StompService.ts
                        messagingTemplate.convertAndSend("/topic/projects/" + taskDto.projectId + "/tasks", taskDto);
                    }
                } catch (Exception ex) {
                    log.warn("Rejected task message from {}: {}", principal.getName(), ex.getMessage());
                    // Envía el error únicamente a la pestaña que ejecutó la acción
                    sendError(principal, sessionId, "No tienes permisos para realizar cambios en esta tarea o ha ocurrido un error.");
                }

                break;

            case Event:
                try{
                    EventMessage eventMessage = objectMapper.convertValue(msg.data, EventMessage.class);
                    EventDto eventsDto = eventService.handleMessage(eventMessage, userPrincipal);

                    if (eventsDto != null && eventsDto.projectId != null) {
                        // Se envía al topic de events que escucha StompService.ts
                        messagingTemplate.convertAndSend("/topic/projects/" + eventsDto.projectId + "/events", eventsDto);
                    }
                } catch (Exception ex) {
                    log.warn("Rejected event message from {}: {}", principal.getName(), ex.getMessage());
                    // Envía el error únicamente a la pestaña que ejecutó la acción
                    sendError(principal, sessionId, "No tienes permisos para realizar cambios en este evento o ha ocurrido un error.");
                }
                break;

            default:
                break;
        }
    }

    /**
     * Without a session, Spring sends it to every open tab of the user but, with messages kept in
     * order, only one of them gets it, which may not be the one that has to undo the change.
     */
    private void sendError(Principal principal, String sessionId, String message) {
        SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId(sessionId);
        headers.setLeaveMutable(true);
        messagingTemplate.convertAndSendToUser(principal.getName(), "/queue/errors", message, headers.getMessageHeaders());
    }
}
