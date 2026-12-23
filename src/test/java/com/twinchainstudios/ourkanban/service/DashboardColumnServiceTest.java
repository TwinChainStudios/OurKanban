package com.twinchainstudios.ourkanban.service;

import java.util.List;
import com.twinchainstudios.ourkanban.dto.domain.projects.CreateColumnRequest;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskMessage;
import com.twinchainstudios.ourkanban.exception.ConflictException;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.service.domain.DashboardColumnService;
import com.twinchainstudios.ourkanban.service.domain.websockets.TaskService;
import com.twinchainstudios.ourkanban.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DashboardColumnServiceTest extends IntegrationTest {

    @Autowired DashboardColumnService columnService;
    @Autowired TaskService taskService;

    User alice, mallory;
    Long project, otherProject;

    @BeforeEach
    void setUp() {
        alice = createUser("alice");
        mallory = createUser("mallory");
        project = createProject(alice, "Kanban");
        otherProject = createProject(mallory, "Other");
    }

    @Test
    void newProjectHasThreeDefaultColumns() {
        assertThat(columnService.getColumns(project, "alice"))
                .extracting(c -> c.name())
                .containsExactly("TO-DO", "IN PROGRESS", "DONE");
    }

    private List<String> names() {
        flushAndClear();
        return columnService.getColumns(project, "alice").stream().map(c -> c.name()).toList();
    }

    @Test
    void columnsKeepTheOrderTheyArePutIn() {
        List<Long> ids = columnService.getColumns(project, "alice").stream().map(c -> c.id()).toList();
        columnService.reorderColumns(project, List.of(ids.get(2), ids.get(0), ids.get(1)), "alice");
        assertThat(names()).containsExactly("DONE", "TO-DO", "IN PROGRESS");

        // Someone else's new column is not lost when an older list is saved.
        columnService.addColumn(project, new CreateColumnRequest("NEW"), "alice");
        columnService.reorderColumns(project, List.of(ids.get(0), 999999L, ids.get(2), ids.get(1)), "alice");
        assertThat(names()).containsExactly("TO-DO", "DONE", "IN PROGRESS", "NEW");

        // A column added after deleting one still goes last.
        columnService.deleteColumn(project, ids.get(0), "alice");
        columnService.addColumn(project, new CreateColumnRequest("LAST"), "alice");
        assertThat(names()).containsExactly("DONE", "IN PROGRESS", "NEW", "LAST");
    }

    @Test
    void nonMemberCannotReorderColumns() {
        assertThatThrownBy(() -> columnService.reorderColumns(project, List.of(firstColumnId(project)), "mallory"))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void cannotDeleteAColumnFromAnotherProject() {
        Long aliceColumn = firstColumnId(project);

        // Mallory is a member of otherProject but the column belongs to project.
        assertThatThrownBy(() -> columnService.deleteColumn(otherProject, aliceColumn, "mallory"))
                .isInstanceOf(NotFoundException.class);
        assertThat(columnRepository.findById(aliceColumn)).isPresent();
    }

    @Test
    void nonMemberCannotDeleteColumns() {
        assertThatThrownBy(() -> columnService.deleteColumn(project, firstColumnId(project), "mallory"))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void cannotDeleteAColumnThatStillHasTasks() {
        Long column = firstColumnId(project);
        TaskMessage m = new TaskMessage();
        m.action = "CREATE";
        m.projectId = project;
        m.columnId = column;
        m.title = "blocker";
        taskService.handleMessage(m, principal(alice));
        flushAndClear();

        assertThatThrownBy(() -> columnService.deleteColumn(project, column, "alice"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void memberCanDeleteAnEmptyColumn() {
        Long column = firstColumnId(project);
        columnService.deleteColumn(project, column, "alice");
        assertThat(columnRepository.findById(column)).isEmpty();
    }
}
