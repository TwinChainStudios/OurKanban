package com.twinchainstudios.ourkanban.controller.domain;

import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.service.Diff;
import com.twinchainstudios.ourkanban.api.service.WebAudit;
import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.dto.domain.projects.DrawerInfo;
import com.twinchainstudios.ourkanban.dto.domain.projects.DrawerRequest;
import com.twinchainstudios.ourkanban.dto.domain.projects.ReorderRequest;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.TaskDrawer;
import com.twinchainstudios.ourkanban.service.domain.ProjectService;
import com.twinchainstudios.ourkanban.service.domain.TaskDrawerService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Drawers for the web app. Tasks are put in them over the board WebSocket (see TaskService). */
@RestController
@RequestMapping("/projects/{projectId}/drawers")
@Transactional
public class TaskDrawerController {

    private final ProjectService projects;
    private final TaskDrawerService drawers;
    private final WebAudit audit;

    public TaskDrawerController(ProjectService projects, TaskDrawerService drawers, WebAudit audit) {
        this.projects = projects;
        this.drawers = drawers;
        this.audit = audit;
    }

    @GetMapping
    public List<DrawerInfo> list(@PathVariable Long projectId, @AuthenticationPrincipal UserPrincipal user) {
        return drawers.list(project(projectId, user)).stream().map(DrawerInfo::from).toList();
    }

    @PostMapping
    public DrawerInfo create(@PathVariable Long projectId, @Valid @RequestBody DrawerRequest request,
                             @AuthenticationPrincipal UserPrincipal user) {
        Project p = project(projectId, user);
        TaskDrawer d = drawers.create(p, request.name(), request.startDate(), request.endDate());
        log("drawer.created", p, d, null, null, user);
        return DrawerInfo.from(d);
    }

    @PutMapping("/{drawerId}")
    public DrawerInfo update(@PathVariable Long projectId, @PathVariable Long drawerId,
                             @Valid @RequestBody DrawerRequest request, @AuthenticationPrincipal UserPrincipal user) {
        Project p = project(projectId, user);
        TaskDrawer d = drawers.find(p, drawerId);
        Diff diff = drawers.update(d, request.name(), request.startDate(), request.endDate());
        if (!diff.isEmpty()) log("drawer.updated", p, d, diff, null, user);
        return DrawerInfo.from(d);
    }

    @PostMapping("/order")
    public ResponseEntity<Void> reorder(@PathVariable Long projectId, @Valid @RequestBody ReorderRequest request,
                                        @AuthenticationPrincipal UserPrincipal user) {
        Project p = project(projectId, user);
        Diff diff = drawers.reorder(p, request.ids());
        if (!diff.isEmpty()) {
            audit.project("drawer.reordered", p, "PROJECT", Ids.PROJECT, p.getId(), p.getName(), diff, null, user.getId(), user.getUsername());
        }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{drawerId}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long drawerId,
                                       @AuthenticationPrincipal UserPrincipal user) {
        Project p = project(projectId, user);
        TaskDrawer d = drawers.find(p, drawerId);
        int released = drawers.delete(d);
        log("drawer.deleted", p, d, null, J.obj("tasksReleased", released), user);
        return ResponseEntity.noContent().build();
    }

    private Project project(Long projectId, UserPrincipal user) {
        return projects.getProjectAndVerifyMembership(projectId, user.getId());
    }

    private void log(String event, Project p, TaskDrawer d, Diff diff, Map<String, Object> data, UserPrincipal user) {
        audit.project(event, p, "DRAWER", Ids.DRAWER, d.getId(), d.getName(), diff, data, user.getId(), user.getUsername());
    }
}
