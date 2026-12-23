package com.twinchainstudios.ourkanban.service.domain.websockets;

import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.dto.domain.projects.CalendarResponse;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventMessage;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.domain.Event;
import com.twinchainstudios.ourkanban.model.domain.EventType;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.repository.domain.EventRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.service.domain.ProjectService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Handles calendar event changes sent over the board WebSocket.
 *
 * The sender must be a current work-group member of msg.projectId, and the event being
 * changed must belong to that project.
 */
@Service
public class EventService {

    private final EventRepository eventRepository;
    private final ProjectMemberRepository memberRepository;
    private final ProjectService projectService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.twinchainstudios.ourkanban.api.service.WebAudit audit;

    public EventService(EventRepository eventRepository,
                        ProjectMemberRepository memberRepository,
                        ProjectService projectService) {
        this.eventRepository = eventRepository;
        this.memberRepository = memberRepository;
        this.projectService = projectService;
    }

    @Transactional
    public EventDto handleMessage(EventMessage msg, UserPrincipal userPrincipal) {
        if (msg.action == null) {
            throw new IllegalArgumentException("action required");
        }
        Project project = projectService.getProjectAndVerifyMembership(msg.projectId, userPrincipal.getId());

        String action = msg.action.toUpperCase();
        Event before = msg.eventId == null || action.equals("CREATE") ? null : eventRepository.findById(msg.eventId).orElse(null);
        String oldText = before == null ? null : before.getText();
        String oldDate = before == null || before.getDate() == null ? null : before.getDate().toString();
        String oldType = before == null || before.getType() == null ? null : before.getType().name();
        EventDto dto = switch (action) {
            case "CREATE" -> createEvent(msg, project, userPrincipal.getId());
            case "MOVE" -> moveEvent(msg, project, userPrincipal.getUsername());
            case "UPDATE" -> updateEvent(msg, project);
            case "DELETE" -> deleteEvent(msg, project);
            default -> throw new IllegalArgumentException("Unknown action: " + msg.action);
        };
        if (audit != null) {
            String event = switch (action) {
                case "CREATE" -> "event.created";
                case "DELETE" -> "event.deleted";
                default -> "event.updated";
            };
            com.twinchainstudios.ourkanban.api.service.Diff diff = null;
            if (before != null && !action.equals("DELETE")) {
                diff = new com.twinchainstudios.ourkanban.api.service.Diff();
                diff.put("title", oldText, dto.text);
                diff.put("startsAt", oldDate, dto.date == null ? null : dto.date.toString());
                diff.put("type", oldType, dto.type);
            }
            audit.project(event, project, "EVENT", "evt", dto.id, dto.text, diff, null, userPrincipal.getId(), userPrincipal.getUsername());
        }
        return dto;
    }

    private EventDto createEvent(EventMessage msg, Project project, Long userId) {
        Event event = new Event();
        if (msg.text != null) event.setText(msg.text);
        if (msg.date != null) event.setDate(msg.date);
        event.setType(msg.type != null ? msg.type : EventType.Meeting);
        event.setAuthor(memberRepository.findByProjectIdAndUserId(project.getId(), userId)
                .orElseThrow(() -> new NotFoundException("User not found in project")));
        event.setProject(project);
        return toDto(eventRepository.save(event), "CREATED", null, null, null);
    }

    private EventDto moveEvent(EventMessage msg, Project project, String moverName) {
        Event event = getEventInProject(msg.eventId, project);
        if (msg.date != null) {
            event.setDate(msg.date);
        }
        return toDto(eventRepository.save(event), "MOVED", msg.positionX, msg.positionY, moverName);
    }

    private EventDto updateEvent(EventMessage msg, Project project) {
        Event event = getEventInProject(msg.eventId, project);
        if (msg.text != null) event.setText(msg.text);
        if (msg.date != null) event.setDate(msg.date);
        if (msg.type != null) event.setType(msg.type);
        return toDto(eventRepository.save(event), "UPDATED", null, null, null);
    }

    private EventDto deleteEvent(EventMessage msg, Project project) {
        Event event = getEventInProject(msg.eventId, project);
        eventRepository.delete(event);
        return toDto(event, "DELETED", null, null, null);
    }

    private Event getEventInProject(Long eventId, Project project) {
        if (eventId == null) {
            throw new IllegalArgumentException("eventId required");
        }
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new NotFoundException("Event not found"));
        if (event.getProject() == null || !event.getProject().getId().equals(project.getId())) {
            throw new ForbiddenOperationException("Event does not belong to this project");
        }
        return event;
    }

    public EventDto toDto(Event event) {
        return toDto(event, null, null, null, null);
    }

    private EventDto toDto(Event event, String action, Integer positionX, Integer positionY, String moverName) {
        return new EventDto(
                event.getId(),
                event.getText(),
                event.getDate(),
                event.getType(),
                event.getProject() != null ? event.getProject().getId() : null,
                event.getAuthor() != null ? event.getAuthor().getId() : null,
                event.getAuthor() != null ? event.getAuthor().getUser().getUsername() : null,
                action,
                positionX,
                positionY,
                moverName);
    }

    @Transactional(readOnly = true)
    public List<CalendarResponse> getProjectEvents(Long projectId, String username) {
        projectService.getProjectAndVerifyMembership(projectId, username);
        EventDto[] events = eventRepository.findByProjectId(projectId).stream()
                .map(this::toDto)
                .toArray(EventDto[]::new);
        return List.of(new CalendarResponse(projectId.intValue(), events.length, events));
    }
}
