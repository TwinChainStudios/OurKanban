package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.TaskDrawer;
import com.twinchainstudios.ourkanban.service.domain.TaskDrawerService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

/** Drawers: sets of tasks for sprints. Tasks are put in one with their {@code drawerId}. */
@RestController("apiDrawersController")
@RequestMapping("/v1/projects/{projectId}/drawers")
@Transactional
public class DrawersController {

    private final Access access;
    private final Views views;
    private final TaskDrawerService drawers;
    private final TaskOps taskOps;
    private final ActivityService activity;

    public DrawersController(Access access, Views views, TaskDrawerService drawers, TaskOps taskOps, ActivityService activity) {
        this.access = access;
        this.views = views;
        this.drawers = drawers;
        this.taskOps = taskOps;
        this.activity = activity;
    }

    private void log(String event, Project p, TaskDrawer d, Diff diff, Map<String, Object> data) {
        activity.event(event).project(p.getWorkGroup().getId(), p.getId())
                .subject("DRAWER", Ids.enc(Ids.DRAWER, d.getId()), d.getName()).changes(diff).data(data).save();
    }

    private static String name(Patch b) {
        String name = b.requireStr("name");
        if (name.length() > TaskDrawer.MAX_NAME_LENGTH) {
            throw ApiException.invalid("name", "too_long", "must be at most " + TaskDrawer.MAX_NAME_LENGTH + " characters");
        }
        return name;
    }

    private static void checkDates(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw ApiException.invalid("endDate", "before_start", "must not be before startDate");
        }
    }

    @GetMapping
    @RequireScope("tasks:read")
    public Map<String, Object> list(@PathVariable String projectId) {
        return ListQuery.all(views.drawers(access.project(projectId, "PROJECT_VIEW")));
    }

    @PostMapping
    @RequireScope("tasks:write")
    public ResponseEntity<Object> create(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "COLUMN_MANAGE");
        Patch b = new Patch(body);
        String name = name(b);
        LocalDate start = b.date("startDate");
        LocalDate end = b.date("endDate");
        checkDates(start, end);
        TaskDrawer d = drawers.create(p, name, start, end);
        log("drawer.created", p, d, null, null);
        return ResponseEntity.status(201).body(views.drawer(d));
    }

    @GetMapping("/{drawerId}")
    @RequireScope("tasks:read")
    public Map<String, Object> get(@PathVariable String projectId, @PathVariable String drawerId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        return views.drawer(taskOps.drawer(p, Ids.dec(Ids.DRAWER, drawerId), null));
    }

    @PatchMapping("/{drawerId}")
    @RequireScope("tasks:write")
    public Map<String, Object> update(@PathVariable String projectId, @PathVariable String drawerId,
                                      @RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Project p = access.writable(projectId, "COLUMN_MANAGE");
        TaskDrawer d = taskOps.drawer(p, Ids.dec(Ids.DRAWER, drawerId), null);
        Concurrency.check(req, d.getVersion(), () -> views.drawer(d));
        Patch b = new Patch(body);
        LocalDate start = b.has("startDate") ? b.date("startDate") : d.getStartDate();
        LocalDate end = b.has("endDate") ? b.date("endDate") : d.getEndDate();
        checkDates(start, end);
        Diff diff = drawers.update(d, b.has("name") ? name(b) : d.getName(), start, end);
        if (!diff.isEmpty()) log("drawer.updated", p, d, diff, null);
        return views.drawer(d);
    }

    @DeleteMapping("/{drawerId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> delete(@PathVariable String projectId, @PathVariable String drawerId,
                                         @RequestParam(defaultValue = "false") boolean dryRun, HttpServletRequest req) {
        Project p = access.writable(projectId, "COLUMN_MANAGE");
        TaskDrawer d = taskOps.drawer(p, Ids.dec(Ids.DRAWER, drawerId), null);
        Concurrency.check(req, d.getVersion(), () -> views.drawer(d));
        Map<String, Object> impact = J.obj("drawer", views.drawer(d), "tasksReleased", drawers.tasksIn(d).size());
        int released = drawers.delete(d);
        log("drawer.deleted", p, d, null, J.obj("tasksReleased", released));
        return DryRun.finish(dryRun, 204, dryRun ? J.obj("wouldDelete", impact) : null);
    }

    @PutMapping("/order")
    @RequireScope("tasks:write")
    public Map<String, Object> reorder(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "COLUMN_MANAGE");
        List<Long> ids = new Patch(body).ids("drawerIds", Ids.DRAWER);
        if (ids == null) throw ApiException.invalid("drawerIds", "required", "is required");
        Set<Long> current = new HashSet<>(drawers.list(p).stream().map(TaskDrawer::getId).toList());
        if (ids.size() != current.size() || !current.equals(new HashSet<>(ids))) {
            throw ApiException.invalid("drawerIds", "incomplete", "must list every drawer of the project exactly once");
        }
        Diff diff = drawers.reorder(p, ids);
        if (!diff.isEmpty()) {
            activity.event("drawer.reordered").project(p.getWorkGroup().getId(), p.getId())
                    .subject("PROJECT", Ids.enc(Ids.PROJECT, p.getId()), p.getName()).changes(diff).save();
        }
        return ListQuery.all(views.drawers(p));
    }
}
