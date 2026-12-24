package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalLayout;
import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.BlackboardElementDto;
import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.BlackboardInfoDto;
import com.twinchainstudios.ourkanban.dto.domain.projects.ColumnInfo;
import com.twinchainstudios.ourkanban.dto.domain.projects.DrawerInfo;
import com.twinchainstudios.ourkanban.dto.domain.websockets.BlackboardUpdate;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.PersonalUpdate;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;
import com.twinchainstudios.ourkanban.model.domain.BlackboardElement;
import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;
import com.twinchainstudios.ourkanban.model.domain.Event;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.Task;
import com.twinchainstudios.ourkanban.model.domain.TaskDrawer;
import com.twinchainstudios.ourkanban.service.domain.websockets.TaskService;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pushes changes to the web app's STOMP topics, so open boards update live. Task and event
 * changes come from the API (the browser's own go through WebSocketController); column, drawer
 * and blackboard changes come from both.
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

    /** The project's complete list of columns in order, after one is added, renamed, moved or deleted. */
    public void columnsChanged(Long projectId, List<DashboardColumn> ordered) {
        send("/topic/projects/" + projectId + "/columns", ordered.stream().map(ColumnInfo::from).toList());
    }

    /** The project's complete list of drawers in order. Tasks of a drawer that is gone are in none. */
    public void drawersChanged(Long projectId, List<TaskDrawer> ordered) {
        send("/topic/projects/" + projectId + "/drawers", ordered.stream().map(DrawerInfo::from).toList());
    }

    public void event(Event e, String action) {
        EventDto dto = new EventDto(e.getId(), e.getText(), e.getDate(), e.getType(), e.getProject().getId(),
                e.getAuthor() != null ? e.getAuthor().getId() : null,
                e.getAuthor() != null ? e.getAuthor().getUser().getUsername() : null, action, null, null, null);
        send("/topic/projects/" + e.getProject().getId() + "/events", dto);
    }

    /** Another theme is active in the project, or none. Open boards then load it. */
    public void themeChanged(Long projectId, Long activeThemeId) {
        send("/topic/projects/" + projectId + "/theme", J.obj("activeThemeId", Ids.enc(Ids.THEME, activeThemeId)));
    }

    // ---------- personal spaces ----------

    /** The projects these users see changed, so their open personal spaces have to read them again. */
    public void personalProjectsChanged(Collection<Long> userIds) {
        for (Long userId : userIds) personal(userId, new PersonalUpdate("PROJECTS", null));
    }

    /** {@code layout} is null after a reset. */
    public void personalLayoutChanged(Long userId, PersonalLayout layout) {
        personal(userId, new PersonalUpdate("LAYOUT", layout));
    }

    private void personal(Long userId, PersonalUpdate update) {
        // A topic that only they can read, not a /user queue: with messages kept in order, Spring
        // delivers those to a single one of the user's open tabs.
        send("/topic/users/" + userId + "/personal-space", update);
    }

    // ---------- blackboards ----------

    // Assigned while the caller holds the project's blackboard lock, so it follows commit
    // order. Starts at the clock so it also keeps growing across restarts.
    private final AtomicLong blackboardSeq = new AtomicLong(System.currentTimeMillis());

    /** Call after flushing, so the element carries the version clients compare. */
    public void elementSaved(BlackboardElement el) {
        blackboards(el.getBlackboard().getProject(), "ELEMENT_SAVED", el.getBlackboard().getId(),
                BlackboardElementDto.from(el), null, null);
    }

    public void elementDeleted(Project p, Long blackboardId, Long elementId) {
        blackboards(p, "ELEMENT_DELETED", blackboardId, null, elementId, null);
    }

    public void boardsChanged(Project p) {
        blackboards(p, "BOARDS_CHANGED", null, null, null, p.getBlackboards().stream().map(BlackboardInfoDto::from).toList());
    }

    private void blackboards(Project p, String type, Long blackboardId, BlackboardElementDto element, Long elementId,
                             List<BlackboardInfoDto> boards) {
        send("/topic/projects/" + p.getId() + "/blackboards",
                new BlackboardUpdate(type, blackboardSeq.incrementAndGet(), blackboardId, element, elementId, boards));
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
