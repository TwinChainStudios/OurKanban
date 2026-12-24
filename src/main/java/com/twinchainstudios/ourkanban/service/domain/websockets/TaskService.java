package com.twinchainstudios.ourkanban.service.domain.websockets;

import java.util.Map;
import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskMessage;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.ProjectMember;
import com.twinchainstudios.ourkanban.model.domain.Task;
import com.twinchainstudios.ourkanban.model.domain.TaskDrawer;
import com.twinchainstudios.ourkanban.model.domain.TaskPriority;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskDrawerRepository;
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
    private final TaskDrawerRepository drawerRepository;
    private final ProjectMemberRepository memberRepository;
    private final ProjectService projectService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.twinchainstudios.ourkanban.api.service.WebAudit audit;

    public TaskService(TaskRepository taskRepository,
            DashboardColumnRepository columnRepository,
            TaskDrawerRepository drawerRepository,
            ProjectMemberRepository memberRepository,
            ProjectService projectService) {
        this.taskRepository = taskRepository;
        this.columnRepository = columnRepository;
        this.drawerRepository = drawerRepository;
        this.memberRepository = memberRepository;
        this.projectService = projectService;
    }

    @Transactional
    public TaskDto handleMessage(TaskMessage msg, UserPrincipal userPrincipal) {
        if (msg.action == null) {
            throw new IllegalArgumentException("action required");
        }
        Project project = projectService.getProjectAndVerifyMembership(msg.projectId, userPrincipal.getId());

        String action = msg.action.toUpperCase();
        Task before = msg.taskId == null || action.equals("CREATE") ? null : taskRepository.findById(msg.taskId).orElse(null);
        Map<String, Object> old = before == null ? null : auditState(before);
        TaskDto dto = switch (action) {
            case "CREATE" -> createTask(msg, project, userPrincipal.getId());
            case "MOVE" -> moveTask(msg, project, userPrincipal.getUsername());
            case "UPDATE" -> updateTask(msg, project);
            case "DRAWER" -> putInDrawer(msg, project);
            case "DELETE" -> deleteTask(msg, project);
            default -> throw new IllegalArgumentException("Unknown action: " + msg.action);
        };
        if (audit != null) {
            String event = switch (action) {
                case "CREATE" -> "task.created";
                case "MOVE" -> "task.moved";
                case "DELETE" -> "task.deleted";
                default -> "task.updated";
            };
            com.twinchainstudios.ourkanban.api.service.Diff diff = null;
            if (old != null && !action.equals("DELETE")) {
                diff = new com.twinchainstudios.ourkanban.api.service.Diff();
                Map<String, Object> now = auditState(taskRepository.findById(dto.id).orElseThrow());
                for (Map.Entry<String, Object> e : now.entrySet()) diff.put(e.getKey(), old.get(e.getKey()), e.getValue());
            }
            audit.project(event, project, "TASK", "tsk", dto.id, dto.title, diff, null, userPrincipal.getId(), userPrincipal.getUsername());
        }
        return dto;
    }

    /** The fields the activity log diffs for web-app edits. */
    private static Map<String, Object> auditState(Task t) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("title", t.getTitle());
        m.put("description", t.getDescription());
        m.put("priority", t.getPriority() == null ? null : t.getPriority().name());
        m.put("columnId", t.getColumn() == null ? null : "col_" + t.getColumn().getId());
        m.put("drawerId", t.getDrawer() == null ? null : "drw_" + t.getDrawer().getId());
        m.put("assigneeIds", t.getAssignee() == null ? java.util.List.of() : java.util.List.of("mem_" + t.getAssignee().getId()));
        m.put("startDate", t.getStartDate() == null ? null : t.getStartDate().toString());
        m.put("endDate", t.getEndDate() == null ? null : t.getEndDate().toString());
        return m;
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
        if (msg.drawerId != null) {
            t.setDrawer(getDrawerInProject(msg.drawerId, project));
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

    /** Its own action because in an UPDATE a missing value means no change, and here null takes the task out. */
    private TaskDto putInDrawer(TaskMessage msg, Project project) {
        Task t = getTaskInProject(msg.taskId, project);
        t.setDrawer(msg.drawerId == null ? null : getDrawerInProject(msg.drawerId, project));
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

    private TaskDrawer getDrawerInProject(Long drawerId, Project project) {
        return drawerRepository.findByIdAndProjectId(drawerId, project.getId())
                .orElseThrow(() -> new NotFoundException("Drawer not found"));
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
                t.getDrawer() != null ? t.getDrawer().getId() : null,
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
