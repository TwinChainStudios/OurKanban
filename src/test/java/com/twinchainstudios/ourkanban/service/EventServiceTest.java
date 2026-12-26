package com.twinchainstudios.ourkanban.service;

import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventMessage;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.domain.EventRepository;
import com.twinchainstudios.ourkanban.service.domain.websockets.EventService;
import com.twinchainstudios.ourkanban.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EventServiceTest extends IntegrationTest {

    @Autowired EventService eventService;
    @Autowired EventRepository eventRepository;

    User alice, mallory;
    Long project, otherProject;

    @BeforeEach
    void setUp() {
        alice = createUser("alice");
        mallory = createUser("mallory");
        project = createProject(alice, "Kanban");
        otherProject = createProject(mallory, "Other");
    }

    private EventMessage msg(String action, Long projectId) {
        EventMessage m = new EventMessage();
        m.action = action;
        m.projectId = projectId;
        return m;
    }

    private EventDto createEvent() {
        EventMessage m = msg("CREATE", project);
        m.text = "Sprint review";
        m.date = LocalDateTime.of(2027, 1, 15, 10, 0);
        return eventService.handleMessage(m, principal(alice));
    }

    @Test
    void memberCanCreateAndListEvents() {
        createEvent();

        var calendar = eventService.getProjectEvents(project, "alice");
        assertThat(calendar.get(0).events()).extracting(e -> e.text).containsExactly("Sprint review");
    }

    @Test
    void cannotEditAnotherProjectsEventByNamingYourOwnProject() {
        Long eventId = createEvent().id;
        flushAndClear();

        EventMessage m = msg("UPDATE", otherProject);
        m.eventId = eventId;
        m.text = "hijacked";

        assertThatThrownBy(() -> eventService.handleMessage(m, principal(mallory)))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThat(eventRepository.findById(eventId).orElseThrow().getText()).isEqualTo("Sprint review");
    }

    @Test
    void moveWithoutPositionDoesNotFail() {
        Long eventId = createEvent().id;
        EventMessage m = msg("MOVE", project);
        m.eventId = eventId;
        m.date = LocalDateTime.of(2027, 1, 16, 10, 0);

        assertThat(eventService.handleMessage(m, principal(alice)).date).isEqualTo(m.date);
    }

    @Test
    void nonMemberCannotReadCalendar() {
        assertThatThrownBy(() -> eventService.getProjectEvents(project, "mallory"))
                .isInstanceOf(NotFoundException.class);
    }
}
