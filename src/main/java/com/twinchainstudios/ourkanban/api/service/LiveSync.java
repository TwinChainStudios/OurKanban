package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;
import com.twinchainstudios.ourkanban.model.domain.Event;
import com.twinchainstudios.ourkanban.model.domain.Task;
import com.twinchainstudios.ourkanban.service.domain.websockets.TaskService;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Pushes changes made through the API to the web app's existing STOMP topics, so open
 * boards update live exactly as when a teammate edits them in the browser.
 */
@Service
public class LiveSync {

    private final SimpMessagingTemplate stomp;
    private final TaskService taskService;

    public LiveSync(@Lazy SimpMessagingTemplate stomp, TaskService taskService) {
        this.stomp = stomp;
        this.taskService = taskService;
    }

    public void task(Task t) {
        TaskDto dto = taskService.toDto(t);
        send("/topic/projects/" + t.getProject().getId() + "/tasks", dto);
    }

    public void taskDeleted(Task t) {
        TaskDto dto = taskService.toDto(t);
        dto.columnId = -1L;
        send("/topic/projects/" + t.getProject().getId() + "/tasks", dto);
    }

    public void event(Event e, String action) {
        EventDto dto = new EventDto(e.getId(), e.getText(), e.getDate(), e.getType(), e.getProject().getId(),
                e.getAuthor() != null ? e.getAuthor().getId() : null,
                e.getAuthor() != null ? e.getAuthor().getUser().getUsername() : null, action, null, null, null);
        send("/topic/projects/" + e.getProject().getId() + "/events", dto);
    }

    private void send(String topic, Object payload) {
        Runnable r = () -> {
            try {
                stomp.convertAndSend(topic, payload);
            } catch (Exception ignored) {
                // live updates are best effort
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() { r.run(); }
            });
        } else {
            r.run();
        }
    }
}
