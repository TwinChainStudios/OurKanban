package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.ColumnExt;
import com.twinchainstudios.ourkanban.api.model.TaskExt;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.Task;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/v1/projects/{projectId}/columns")
@Transactional
public class ColumnsController {

    private final Access access;
    private final Views views;
    private final DashboardColumnRepository columns;
    private final TaskRepository tasks;
    private final TaskOps taskOps;
    private final ActivityService activity;
    private final LiveSync live;

    public ColumnsController(Access access, Views views, DashboardColumnRepository columns, TaskRepository tasks,
                             TaskOps taskOps, ActivityService activity, LiveSync live) {
        this.access = access;
        this.views = views;
        this.columns = columns;
        this.tasks = tasks;
        this.taskOps = taskOps;
        this.activity = activity;
        this.live = live;
    }

    private List<DashboardColumn> ordered(Project p) {
        return columns.findByProjectIdOrderByPositionAscIdAsc(p.getId());
    }

    private void log(String event, Project p, DashboardColumn c, Diff d, Map<String, Object> data) {
        activity.event(event).project(p.getWorkGroup().getId(), p.getId())
                .subject("COLUMN", Ids.enc(Ids.COLUMN, c.getId()), c.getName()).changes(d).data(data).save();
    }

    private List<Object> viewAll(Project p) {
        Set<Long> done = views.doneColumnIds(p);
        return ordered(p).stream().map(c -> (Object) views.column(c, done)).toList();
    }

    private Map<String, Object> view(Project p, DashboardColumn c) {
        return views.column(c, views.doneColumnIds(p));
    }

    /** Renumbers positions 0..n-1 in the given order. */
    private void renumber(List<DashboardColumn> list) {
        for (int i = 0; i < list.size(); i++) list.get(i).setPosition(i);
        columns.saveAll(list);
    }

    private void validateWip(Integer wip) {
        if (wip != null && (wip < 1 || wip > 999)) throw ApiException.invalid("wipLimit", "range", "must be between 1 and 999");
    }

    private void validateColor(String color) {
        if (color != null && !color.matches("#[0-9a-fA-F]{6}")) throw ApiException.invalid("color", "format", "must be a hex colour like #4F46E5");
    }

    @GetMapping
    @RequireScope("tasks:read")
    public Map<String, Object> list(@PathVariable String projectId) {
        return ListQuery.all(viewAll(access.project(projectId, "PROJECT_VIEW")));
    }

    @PostMapping
    @RequireScope("tasks:write")
    public ResponseEntity<Object> create(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "COLUMN_MANAGE");
        Patch b = new Patch(body);
        String name = b.requireStr("name");
        if (name.length() > 100) throw ApiException.invalid("name", "too_long", "must be at most 100 characters");
        if (ordered(p).stream().anyMatch(c -> c.getName().equalsIgnoreCase(name))) throw ApiException.invalid("name", "duplicate", "a column with that name already exists");
        Integer wip = b.integer("wipLimit");
        validateWip(wip);
        String color = b.str("color", 7);
        validateColor(color);
        List<DashboardColumn> list = new ArrayList<>(ordered(p));
        Integer pos = b.integer("position");
        int at = pos == null ? list.size() : Math.max(0, Math.min(pos, list.size()));
        DashboardColumn c = new DashboardColumn();
        c.setName(name);
        c.setProject(p);
        c.setPosition(at);
        columns.save(c);
        p.getColumns().add(c);
        list.add(at, c);
        renumber(list);
        ColumnExt e = views.ext(c);
        e.color = color;
        e.wipLimit = wip;
        if (b.has("isDone")) e.done = b.bool("isDone");
        log("column.created", p, c, null, null);
        live.columnsChanged(p.getId(), ordered(p));
        return ResponseEntity.status(201).body(view(p, c));
    }

    @GetMapping("/{columnId}")
    @RequireScope("tasks:read")
    public Map<String, Object> get(@PathVariable String projectId, @PathVariable String columnId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        return view(p, taskOps.column(p, Ids.dec(Ids.COLUMN, columnId), null));
    }

    @PatchMapping("/{columnId}")
    @RequireScope("tasks:write")
    public Map<String, Object> update(@PathVariable String projectId, @PathVariable String columnId,
                                      @RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Project p = access.writable(projectId, "COLUMN_MANAGE");
        DashboardColumn c = taskOps.column(p, Ids.dec(Ids.COLUMN, columnId), null);
        ColumnExt e = views.ext(c);
        Concurrency.check(req, e.revision, () -> view(p, c));
        Patch b = new Patch(body);
        Diff d = new Diff();
        if (b.has("name")) {
            String name = b.requireStr("name");
            if (name.length() > 100) throw ApiException.invalid("name", "too_long", "must be at most 100 characters");
            if (ordered(p).stream().anyMatch(x -> !x.getId().equals(c.getId()) && x.getName().equalsIgnoreCase(name)))
                throw ApiException.invalid("name", "duplicate", "a column with that name already exists");
            d.put("name", c.getName(), name);
            c.setName(name);
        }
        if (b.has("color")) {
            String color = b.str("color", 7);
            validateColor(color);
            d.put("color", e.color, color);
            e.color = color;
        }
        if (b.has("wipLimit")) {
            Integer wip = b.integer("wipLimit");
            validateWip(wip);
            d.put("wipLimit", e.wipLimit, wip);
            e.wipLimit = wip;
        }
        if (b.has("isDone")) {
            Boolean done = b.bool("isDone");
            d.put("isDone", e.done, done);
            e.done = done;
        }
        if (b.has("position")) {
            Integer pos = b.integer("position");
            if (pos == null) throw ApiException.invalid("position", "required", "cannot be null");
            List<DashboardColumn> list = new ArrayList<>(ordered(p));
            list.removeIf(x -> x.getId().equals(c.getId()));
            list.add(Math.max(0, Math.min(pos, list.size())), c);
            d.put("position", c.getPosition(), list.indexOf(c));
            renumber(list);
        }
        if (!d.isEmpty()) {
            e.revision++;
            columns.save(c);
            log("column.updated", p, c, d, null);
            live.columnsChanged(p.getId(), ordered(p));
        }
        return view(p, c);
    }

    @DeleteMapping("/{columnId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> delete(@PathVariable String projectId, @PathVariable String columnId,
                                         @RequestParam(required = false) String moveTasksTo,
                                         @RequestParam(defaultValue = "false") boolean dryRun) {
        Project p = access.writable(projectId, "COLUMN_MANAGE");
        DashboardColumn c = taskOps.column(p, Ids.dec(Ids.COLUMN, columnId), null);
        List<Task> inside = new ArrayList<>(c.getTasks());
        DashboardColumn target = null;
        if (moveTasksTo != null) {
            target = taskOps.column(p, Ids.dec(Ids.COLUMN, moveTasksTo), "moveTasksTo");
            if (target.getId().equals(c.getId())) throw ApiException.invalid("moveTasksTo", "same_column", "must be another column");
        } else if (!inside.isEmpty()) {
            throw new ApiException(409, "column_not_empty", "The column has " + inside.size() + " task(s); pass moveTasksTo to move them first")
                    .with("taskCount", inside.size());
        }
        if (ordered(p).size() <= 1) throw ApiException.conflict("A project must keep at least one column");
        Set<Long> done = views.doneColumnIds(p);
        double base = target == null ? 0 : target.getTasks().stream().mapToDouble(t -> views.ext(t).position).max().orElse(0);
        for (Task t : inside) {
            TaskExt te = views.ext(t);
            c.getTasks().remove(t);
            t.setColumn(target);
            target.getTasks().add(t);
            te.position = base += 1024;
            if (done.contains(target.getId())) {
                if (te.completedAt == null) te.completedAt = java.time.Instant.now();
            } else te.completedAt = null;
            tasks.save(t);
            live.task(t);
        }
        Map<String, Object> impact = J.obj("column", view(p, c), "tasksMoved", inside.size(), "movedTo", moveTasksTo);
        log("column.deleted", p, c, null, J.obj("tasksMoved", inside.size(), "movedTo", moveTasksTo));
        p.getColumns().remove(c);
        views.dropExt(ColumnExt.class, c.getId());
        columns.delete(c);
        columns.flush();
        List<DashboardColumn> rest = new ArrayList<>(ordered(p));
        renumber(rest);
        if (!dryRun) live.columnsChanged(p.getId(), rest);
        // A deleted default column falls back to the first column.
        Map<String, Object> settings = views.settings(p);
        if (columnId.equals(settings.get("defaultColumnId"))) {
            settings.put("defaultColumnId", null);
            views.ext(p).settings = views.writeJson(settings);
        }
        return DryRun.finish(dryRun, 204, dryRun ? J.obj("wouldDelete", impact) : null);
    }

    @PutMapping("/order")
    @RequireScope("tasks:write")
    public Map<String, Object> reorder(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "COLUMN_MANAGE");
        Patch b = new Patch(body);
        List<Long> ids = b.ids("columnIds", Ids.COLUMN);
        if (ids == null) throw ApiException.invalid("columnIds", "required", "is required");
        List<DashboardColumn> current = ordered(p);
        Set<Long> currentIds = new HashSet<>(current.stream().map(DashboardColumn::getId).toList());
        if (ids.size() != current.size() || !currentIds.equals(new HashSet<>(ids)))
            throw ApiException.invalid("columnIds", "incomplete", "must list every column of the project exactly once");
        Map<Long, DashboardColumn> byId = new HashMap<>();
        current.forEach(c -> byId.put(c.getId(), c));
        List<String> before = current.stream().map(c -> Ids.enc(Ids.COLUMN, c.getId())).toList();
        List<DashboardColumn> list = ids.stream().map(byId::get).toList();
        renumber(new ArrayList<>(list));
        List<String> after = list.stream().map(c -> Ids.enc(Ids.COLUMN, c.getId())).toList();
        if (!before.equals(after)) {
            Diff d = new Diff();
            d.put("columnIds", before, after);
            activity.event("column.reordered").project(p.getWorkGroup().getId(), p.getId())
                    .subject("PROJECT", Ids.enc(Ids.PROJECT, p.getId()), p.getName()).changes(d).save();
            live.columnsChanged(p.getId(), list);
        }
        return ListQuery.all(viewAll(p));
    }
}
