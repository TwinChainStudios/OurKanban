package com.twinchainstudios.ourkanban.service;

import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskMessage;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.domain.TaskRepository;
import com.twinchainstudios.ourkanban.service.domain.websockets.TaskService;
import com.twinchainstudios.ourkanban.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TaskServiceTest extends IntegrationTest {

    @Autowired TaskService taskService;
    @Autowired TaskRepository taskRepository;

    User alice, bob, mallory;
    Long project, otherProject;

    @BeforeEach
    void setUp() {
        alice = createUser("alice");
        bob = createUser("bob");
        mallory = createUser("mallory");
        project = createProject(alice, "Kanban", bob);
        otherProject = createProject(mallory, "Other");
    }

    private TaskMessage msg(String action, Long projectId) {
        TaskMessage m = new TaskMessage();
        m.action = action;
        m.projectId = projectId;
        return m;
    }

    private TaskDto createTask(User as, String title) {
        TaskMessage m = msg("CREATE", project);
        m.title = title;
        m.columnId = firstColumnId(project);
        m.priority = "HIGH";
        return taskService.handleMessage(m, principal(as));
    }

    @Test
    void memberCanCreateTaskWithThemselvesAsAuthor() {
        TaskDto dto = createTask(bob, "Write tests");

        assertThat(dto.id).isNotNull();
        assertThat(dto.projectId).isEqualTo(project);
        assertThat(dto.authorName).isEqualTo("bob");
        assertThat(dto.priority).isEqualTo("HIGH");
    }

    @Test
    void nonMemberCannotCreateTask() {
        TaskMessage m = msg("CREATE", project);
        m.title = "sneaky";

        // A non-member gets 404 (not 403), so project ids can't be probed. See ProjectService.
        assertThatThrownBy(() -> taskService.handleMessage(m, principal(mallory)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void nonMemberCannotDeleteTaskEvenWhenNamingTheirOwnProject() {
        Long taskId = createTask(alice, "Keep me").id;
        flushAndClear();

        // Mallory is a member of otherProject, so the membership check passes;
        // the task-belongs-to-project check must stop her.
        TaskMessage m = msg("DELETE", otherProject);
        m.taskId = taskId;

        assertThatThrownBy(() -> taskService.handleMessage(m, principal(mallory)))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThat(taskRepository.findById(taskId)).isPresent();
    }

    @Test
    void cannotMoveTaskIntoAnotherProjectsColumn() {
        Long taskId = createTask(alice, "Stay here").id;
        TaskMessage m = msg("MOVE", project);
        m.taskId = taskId;
        m.columnId = firstColumnId(otherProject);

        assertThatThrownBy(() -> taskService.handleMessage(m, principal(alice)))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void memberCanMoveUpdateAndDeleteTask() {
        Long taskId = createTask(alice, "Old title").id;
        Long lastColumn = columnRepository.findByProjectIdOrderByPositionAscIdAsc(project).get(2).getId();

        TaskMessage move = msg("MOVE", project);
        move.taskId = taskId;
        move.columnId = lastColumn;
        assertThat(taskService.handleMessage(move, principal(bob)).columnId).isEqualTo(lastColumn);

        TaskMessage update = msg("UPDATE", project);
        update.taskId = taskId;
        update.title = "New title";
        assertThat(taskService.handleMessage(update, principal(bob)).title).isEqualTo("New title");

        TaskMessage delete = msg("DELETE", project);
        delete.taskId = taskId;
        assertThat(taskService.handleMessage(delete, principal(bob)).columnId).isEqualTo(-1L);
        assertThat(taskRepository.findById(taskId)).isEmpty();
    }

    @Test
    void removedMemberLosesAccess() {
        workGroupService.removeMember(
                projectService.getProjectAndVerifyMembership(project, alice.getId()).getWorkGroup().getId(),
                bob.getId(), "alice");
        flushAndClear();

        assertThatThrownBy(() -> createTask(bob, "after removal"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void unknownPriorityIsRejectedAsBadInput() {
        TaskMessage m = msg("CREATE", project);
        m.title = "x";
        m.priority = "URGENT!!";

        assertThatThrownBy(() -> taskService.handleMessage(m, principal(alice)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
