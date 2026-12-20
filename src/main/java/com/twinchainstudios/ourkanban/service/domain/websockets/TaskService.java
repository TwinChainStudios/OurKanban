package com.twinchainstudios.ourkanban.service.domain.websockets;

import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskMessage;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.ProjectMember;
import com.twinchainstudios.ourkanban.model.domain.Task;
import com.twinchainstudios.ourkanban.model.domain.TaskPriority;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskRepository;
import com.twinchainstudios.ourkanban.service.domain.ProjectService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles task changes sent over the board WebSocket.
 *
 * Every action first verifies that the sender is a member of msg.projectId, and every
 * referenced entity (task, column, assignee) must belong to that same project. Without
 * this, any logged-in user could edit or delete any task by guessing its id.
 */
@Service
public class TaskService {

    private final TaskRepository taskRepository;
    private final DashboardColumnRepository columnRepository;
    private final ProjectMemberRepository memberRepository;
    private final ProjectService projectService;

    public TaskService(TaskRepository taskRepository,
            DashboardColumnRepository columnRepository,
            ProjectMemberRepository memberRepository,
            ProjectService projectService) {
        this.taskRepository = taskRepository;
        this.columnRepository = columnRepository;
        this.memberRepository = memberRepository;
        this.projectService = projectService;
    }

    @Transactional
    public TaskDto handleMessage(TaskMessage msg, UserPrincipal userPrincipal) {
        if (msg.action == null) {
            throw new IllegalArgumentException("action required");
        }
        Project project = projectService.getProjectAndVerifyMembership(msg.projectId, userPrincipal.getId());

        switch (msg.action.toUpperCase()) {
            case "CREATE":
                return createTask(msg, project, userPrincipal.getId());
            case "MOVE":
                return moveTask(msg, project, userPrincipal.getUsername());
            case "UPDATE":
                return updateTask(msg, project);
            case "DELETE":
                return deleteTask(msg, project);
            default:
                throw new IllegalArgumentException("Unknown action: " + msg.action);
        }
    }

    private TaskDto createTask(TaskMessage msg, Project project, Long userId) {
        if (msg.title == null || msg.title.isBlank()) {
            throw new IllegalArgumentException("title required");
        }
        Task t = new Task();
        t.setTitle(msg.title);
        t.setDescription(msg.description != null ? msg.description : "");
        t.setProject(project);
        t.setAuthor(memberRepository.findByProjectIdAndUserId(project.getId(), userId)
                .orElseThrow(() -> new NotFoundException("User not found in project")));
        if (msg.columnId != null) {
            t.setColumn(getColumnInProject(msg.columnId, project));
        }
        if (msg.assigneeId != null) {
            t.setAssignee(getMemberInProject(msg.assigneeId, project));
        }
        if (msg.priority != null) {
            t.setPriority(TaskPriority.valueOf(msg.priority.toUpperCase()));
        }
        if (msg.dateStart != null) t.setStartDate(msg.dateStart);
        if (msg.dateEnd != null) t.setEndDate(msg.dateEnd);
        return toDto(taskRepository.save(t));
    }

    private TaskDto moveTask(TaskMessage msg, Project project, String moverName) {
        Task t = getTaskInProject(msg.taskId, project);
        if (msg.columnId != null) {
            t.setColumn(getColumnInProject(msg.columnId, project));
        }
        Task saved = taskRepository.save(t);
        return toDto(saved, msg.positionX, msg.positionY, moverName);
    }

    private TaskDto updateTask(TaskMessage msg, Project project) {
        Task t = getTaskInProject(msg.taskId, project);
        if (msg.title != null) t.setTitle(msg.title);
        if (msg.description != null) t.setDescription(msg.description);
        if (msg.priority != null) t.setPriority(TaskPriority.valueOf(msg.priority.toUpperCase()));
        if (msg.assigneeId != null) t.setAssignee(getMemberInProject(msg.assigneeId, project));
        if (msg.dateStart != null) t.setStartDate(msg.dateStart);
        if (msg.dateEnd != null) t.setEndDate(msg.dateEnd);
        return toDto(taskRepository.save(t));
    }

    private TaskDto deleteTask(TaskMessage msg, Project project) {
        Task t = getTaskInProject(msg.taskId, project);
        taskRepository.delete(t);
        TaskDto deleted = toDto(t);
        deleted.columnId = -1L;
        return deleted;
    }

    // --- lookups scoped to the project ---

    private Task getTaskInProject(Long taskId, Project project) {
        if (taskId == null) {
            throw new IllegalArgumentException("taskId required");
        }
        Task t = taskRepository.findByIdForUpdate(taskId)
                .orElseThrow(() -> new NotFoundException("Task not found"));
        if (t.getProject() == null || !t.getProject().getId().equals(project.getId())) {
            throw new ForbiddenOperationException("Task does not belong to this project");
        }
        return t;
    }

    private DashboardColumn getColumnInProject(Long columnId, Project project) {
        DashboardColumn c = columnRepository.findById(columnId)
                .orElseThrow(() -> new NotFoundException("Column not found"));
        if (!c.getProject().getId().equals(project.getId())) {
            throw new ForbiddenOperationException("Column does not belong to this project");
        }
        return c;
    }

    private ProjectMember getMemberInProject(Long memberId, Project project) {
        ProjectMember m = memberRepository.findById(memberId)
                .orElseThrow(() -> new NotFoundException("Assignee not found"));
        if (!m.getProject().getId().equals(project.getId())) {
            throw new ForbiddenOperationException("Assignee does not belong to this project");
        }
        return m;
    }

    // --- mapping ---

    public TaskDto toDto(Task t) {
        return toDto(t, 0, 0, null);
    }

    private TaskDto toDto(Task t, int positionX, int positionY, String moverName) {
        return new TaskDto(
                t.getId(),
                t.getTitle(),
                t.getDescription(),
                t.getPriority() != null ? t.getPriority().name() : null,
                t.getColumn() != null ? t.getColumn().getId() : null,
                t.getProject() != null ? t.getProject().getId() : null,
                t.getAssignee() != null ? t.getAssignee().getId() : null,
                t.getAssignee() != null ? t.getAssignee().getUser().getUsername() : null,
                t.getAuthor() != null ? t.getAuthor().getId() : null,
                t.getAuthor() != null ? t.getAuthor().getUser().getUsername() : null,
                positionX,
                positionY,
                t.getStartDate(),
                t.getEndDate(),
                moverName);
    }
}
