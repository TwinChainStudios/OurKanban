package com.twinchainstudios.ourkanban.service.domain;

import com.twinchainstudios.ourkanban.api.core.Order;
import com.twinchainstudios.ourkanban.api.service.LiveSync;
import com.twinchainstudios.ourkanban.dto.domain.projects.ColumnResponse;
import com.twinchainstudios.ourkanban.dto.domain.projects.CreateColumnRequest;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;
import com.twinchainstudios.ourkanban.exception.ConflictException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;

import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.twinchainstudios.ourkanban.service.domain.websockets.TaskService;

import java.util.List;

@Service
public class DashboardColumnService {

    private final ProjectService projectService;
    private final TaskService taskService;
    private final DashboardColumnRepository dashboardColumnRepository;
    private final LiveSync live;

    public DashboardColumnService(ProjectService projectService,
            TaskService taskService,
            DashboardColumnRepository dashboardColumnRepository,
            LiveSync live) {
        this.projectService = projectService;
        this.taskService = taskService;
        this.dashboardColumnRepository = dashboardColumnRepository;
        this.live = live;
    }

    @Transactional(readOnly = true)
    public List<ColumnResponse> getColumns(Long projectId, String username) {
        projectService.getProjectAndVerifyMembership(projectId, username);
        return ordered(projectId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public ColumnResponse addColumn(Long projectId, CreateColumnRequest request, String username) {
        Project project = projectService.getProjectAndVerifyMembership(projectId, username);

        DashboardColumn column = new DashboardColumn();
        column.setName(request.name());
        column.setPosition(calculateNextPosition(projectId));
        column.setProject(project);

        try {
            column = dashboardColumnRepository.save(column);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("A column with that name already exists in this project");
        }

        changed(projectId);
        return toResponse(column);
    }

    @Transactional
    public void deleteColumn(Long projectId, Long columnId, String username) {
        projectService.getProjectAndVerifyMembership(projectId, username);
        DashboardColumn column = dashboardColumnRepository.findById(columnId)
                .filter(c -> c.getProject().getId().equals(projectId))
                .orElseThrow(() -> new NotFoundException("Column not found"));
        if (!column.getTasks().isEmpty()) {
            throw new ConflictException("Move or delete the tasks in this column before deleting it");
        }
        dashboardColumnRepository.delete(column);
        changed(projectId);
    }

    /** Stores the order chosen by dragging; see {@link Order#by} for columns it does not name. */
    @Transactional
    public void reorderColumns(Long projectId, List<Long> ids, String username) {
        projectService.getProjectAndVerifyMembership(projectId, username);
        List<DashboardColumn> columns = Order.by(ordered(projectId), DashboardColumn::getId, ids);
        for (int i = 0; i < columns.size(); i++) columns.get(i).setPosition(i);
        changed(projectId);
    }

    private List<DashboardColumn> ordered(Long projectId) {
        return dashboardColumnRepository.findByProjectIdOrderByPositionAscIdAsc(projectId);
    }

    private void changed(Long projectId) {
        live.columnsChanged(projectId, ordered(projectId));
    }

    private int calculateNextPosition(Long projectId) {
        // Not the count: after deleting a column that number may already be taken.
        return ordered(projectId).stream().mapToInt(DashboardColumn::getPosition).max().orElse(-1) + 1;
    }

    private ColumnResponse toResponse(DashboardColumn column) {
        TaskDto[] tasks = column.getTasks().stream()
                .map(taskService::toDto)
                .toArray(TaskDto[]::new);

        ColumnResponse columnResponse = new ColumnResponse(column.getId(), column.getName(), column.getPosition(),
                column.getTasks().size(), tasks);
        return columnResponse;
    }
}
