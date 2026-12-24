package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/v1/projects/{projectId}")
@Transactional
public class TasksController {

    private static final int BULK_MAX = 100;

    private final Access access;
    private final Views views;
    private final TaskOps ops;
    private final TaskLabelRepo taskLabels;
    private final CommentRepo comments;
    private final ChecklistRepo checklist;
    private final TrashRepo trash;
    private final ActivityRepo activityRepo;
    private final ActivityService activity;
    private final LiveSync live;

    public TasksController(Access access, Views views, TaskOps ops, TaskLabelRepo taskLabels, CommentRepo comments,
                           ChecklistRepo checklist, TrashRepo trash, ActivityRepo activityRepo, ActivityService activity, LiveSync live) {
        this.access = access;
        this.views = views;
        this.ops = ops;
        this.taskLabels = taskLabels;
        this.comments = comments;
        this.checklist = checklist;
        this.trash = trash;
        this.activityRepo = activityRepo;
        this.activity = activity;
        this.live = live;
    }

    private static Set<String> expand(String expand) {
        return J.csvSet(expand);
    }

    // ---------- filtering ----------

    /** Shared by listTasks and the filter form of bulkUpdateTasks. */
    private List<Task> filter(Project p, java.util.function.Function<String, String> param) {
        Map<Long, TaskExt> exts = views.exts(p.getTasks());
        Set<Long> done = views.doneColumnIds(p);
        Long columnId = param.apply("columnId") == null ? null : Ids.dec(Ids.COLUMN, param.apply("columnId"));
        String drawer = param.apply("drawerId");
        Long drawerId = drawer == null || drawer.equals("none") ? null : Ids.dec(Ids.DRAWER, drawer);
        String assignee = param.apply("assigneeId");
        Long assigneeId = null;
        if (assignee != null && assignee.equals("me")) {
            assigneeId = access.member(p).getId();
        } else if (assignee != null && !assignee.equals("none")) {
            assigneeId = Ids.dec(Ids.MEMBER, assignee);
        }
        Set<String> priorities = J.csvSet(param.apply("priority")).stream().map(String::toUpperCase).collect(Collectors.toSet());
        for (String pr : priorities) {
            try { TaskPriority.valueOf(pr); } catch (IllegalArgumentException ex) { throw ApiException.invalid("priority", "enum", "unknown priority " + pr); }
        }
        Long labelId = param.apply("labelId") == null ? null : Ids.dec(Ids.LABEL, param.apply("labelId"));
        Set<Long> withLabel = labelId == null ? null : taskLabels.findByTaskIdIn(exts.keySet()).stream()
                .filter(tl -> tl.labelId.equals(labelId)).map(tl -> tl.taskId).collect(Collectors.toSet());
        String status = Optional.ofNullable(param.apply("status")).orElse("ALL").toUpperCase();
        if (!Set.of("OPEN", "DONE", "ALL").contains(status)) throw ApiException.invalid("status", "enum", "must be OPEN, DONE or ALL");
        LocalDate dueBefore = date("dueBefore", param.apply("dueBefore"));
        LocalDate dueAfter = date("dueAfter", param.apply("dueAfter"));
        boolean overdue = "true".equalsIgnoreCase(param.apply("overdue"));
        Instant updatedSince = param.apply("updatedSince") == null ? null : Patch.parseInstant("updatedSince", param.apply("updatedSince"));
        Instant updatedBefore = param.apply("updatedBefore") == null ? null : instantOrDate("updatedBefore", param.apply("updatedBefore"));
        String archivedParam = param.apply("archived");
        Boolean archived = archivedParam == null ? Boolean.FALSE : archivedParam.equalsIgnoreCase("all") ? null : Boolean.valueOf(archivedParam);
        String q = param.apply("q") == null ? null : param.apply("q").toLowerCase();
        Set<Long> commentHits = q == null ? Set.of() : comments.findByProjectId(p.getId()).stream()
                .filter(c -> c.body != null && c.body.toLowerCase().contains(q)).map(c -> c.taskId).collect(Collectors.toSet());
        LocalDate today = LocalDate.now();
        Long fAssignee = assigneeId;
        return p.getTasks().stream().filter(t -> {
            TaskExt e = exts.get(t.getId());
            boolean isDone = t.getColumn() != null && done.contains(t.getColumn().getId());
            if (columnId != null && (t.getColumn() == null || !t.getColumn().getId().equals(columnId))) return false;
            if ("none".equals(drawer) && t.getDrawer() != null) return false;
            if (drawerId != null && (t.getDrawer() == null || !t.getDrawer().getId().equals(drawerId))) return false;
            if ("none".equals(assignee) && t.getAssignee() != null) return false;
            if (fAssignee != null && (t.getAssignee() == null || !t.getAssignee().getId().equals(fAssignee))) return false;
            if (!priorities.isEmpty() && (t.getPriority() == null || !priorities.contains(t.getPriority().name()))) return false;
            if (withLabel != null && !withLabel.contains(t.getId())) return false;
            if (status.equals("OPEN") && isDone || status.equals("DONE") && !isDone) return false;
            if (dueBefore != null && (t.getEndDate() == null || !t.getEndDate().isBefore(dueBefore))) return false;
            if (dueAfter != null && (t.getEndDate() == null || !t.getEndDate().isAfter(dueAfter))) return false;
            if (overdue && (isDone || t.getEndDate() == null || !t.getEndDate().isBefore(today))) return false;
            Instant updated = Views.updatedAt(t, e);
            if (updatedSince != null && (updated == null || updated.isBefore(updatedSince))) return false;
            if (updatedBefore != null && (updated == null || !updated.isBefore(updatedBefore))) return false;
            if (archived != null && archived != e.archived) return false;
            if (q != null) {
                boolean hit = t.getTitle().toLowerCase().contains(q)
                        || t.getDescription() != null && t.getDescription().toLowerCase().contains(q)
                        || commentHits.contains(t.getId())
                        || ("#" + e.number).equals(q);
                if (!hit) return false;
            }
            return true;
        }).sorted(boardOrder(exts)).toList();
    }

    private static LocalDate date(String field, String v) {
        if (v == null) return null;
        try { return LocalDate.parse(v); } catch (Exception ex) { throw ApiException.invalid(field, "format", "must be a date (YYYY-MM-DD)"); }
    }

    private static Instant instantOrDate(String field, String v) {
        if (v.length() == 10) return date(field, v).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
        return Patch.parseInstant(field, v);
    }

    private static Comparator<Task> boardOrder(Map<Long, TaskExt> exts) {
        return Comparator.<Task>comparingInt(t -> t.getColumn() == null ? Integer.MAX_VALUE : t.getColumn().getPosition())
                .thenComparingDouble(t -> Optional.ofNullable(exts.get(t.getId()).position).orElse(0.0))
                .thenComparing(Task::getId);
    }

    private static final Map<String, Integer> PRIORITY_RANK = Map.of("LOW", 0, "MEDIUM", 1, "HIGH", 2, "CRITICAL", 3);

    @GetMapping("/tasks")
    @RequireScope("tasks:read")
    public Map<String, Object> list(@PathVariable String projectId, @RequestParam(required = false) String expand, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ListQuery q = ListQuery.of(req);
        List<Task> list = filter(p, q::param);
        Map<Long, TaskExt> exts = views.exts(list);
        Map<String, Comparator<Task>> sorts = new LinkedHashMap<>();
        sorts.put("position", boardOrder(exts));
        sorts.put("number", Comparator.comparing(t -> exts.get(t.getId()).number));
        sorts.put("title", Comparator.comparing(t -> t.getTitle().toLowerCase()));
        sorts.put("createdAt", Comparator.comparing(t -> Optional.ofNullable(t.getCreatedAt()).orElse(Instant.EPOCH)));
        sorts.put("updatedAt", Comparator.comparing(t -> Optional.ofNullable(Views.updatedAt(t, exts.get(t.getId()))).orElse(Instant.EPOCH)));
        sorts.put("endDate", Comparator.comparing(Task::getEndDate, Comparator.nullsLast(Comparator.naturalOrder())));
        sorts.put("startDate", Comparator.comparing(Task::getStartDate, Comparator.nullsLast(Comparator.naturalOrder())));
        sorts.put("priority", Comparator.comparing(t -> PRIORITY_RANK.getOrDefault(t.getPriority() == null ? "MEDIUM" : t.getPriority().name(), 1)));
        Set<String> ex = expand(expand);
        Map<String, Object> page = q.page(list, sorts, t -> t);
        @SuppressWarnings("unchecked")
        List<Task> slice = (List<Task>) page.get("data");
        page.put("data", views.tasks(slice, ex));
        return page;
    }

    @PostMapping("/tasks")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> create(@PathVariable String projectId, @RequestParam(defaultValue = "false") boolean dryRun,
                                         @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_CREATE");
        Task t = ops.create(p, new Patch(body));
        return DryRun.finish(dryRun, 201, views.task(t));
    }

    @GetMapping("/tasks/{taskId}")
    @RequireScope("tasks:read")
    public Map<String, Object> get(@PathVariable String projectId, @PathVariable String taskId, @RequestParam(required = false) String expand) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Task t = ops.find(p, taskId);
        Set<String> ex = expand(expand);
        Map<String, Object> m = views.task(t, ex);
        if (ex.contains("checklist")) m.put("checklistItems", checklist.findByTaskIdOrderByPositionAscIdAsc(t.getId()).stream().map(views::checklistItem).toList());
        if (ex.contains("labels")) m.put("labels", taskLabels.findByTaskId(t.getId()).stream().map(tl -> Ids.enc(Ids.LABEL, tl.labelId)).toList());
        return m;
    }

    private void ifMatch(HttpServletRequest req, Task t) {
        Concurrency.check(req, t.getVersion() == null ? 0 : t.getVersion(), () -> views.task(t));
    }

    @PatchMapping("/tasks/{taskId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> update(@PathVariable String projectId, @PathVariable String taskId,
                                         @RequestParam(defaultValue = "false") boolean dryRun,
                                         @RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        ifMatch(req, t);
        ops.update(p, t, new Patch(body));
        return DryRun.finish(dryRun, 200, views.task(t));
    }

    @DeleteMapping("/tasks/{taskId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> delete(@PathVariable String projectId, @PathVariable String taskId,
                                         @RequestParam(defaultValue = "false") boolean dryRun, HttpServletRequest req) {
        Project p = access.writable(projectId, "TASK_DELETE");
        Task t = ops.find(p, taskId);
        ifMatch(req, t);
        Map<String, Object> view = views.task(t);
        ops.delete(p, t);
        return DryRun.finish(dryRun, 204, dryRun ? J.obj("wouldDelete", view) : null);
    }

    @PostMapping("/tasks/{taskId}/move")
    @RequireScope("tasks:write")
    public Map<String, Object> move(@PathVariable String projectId, @PathVariable String taskId,
                                    @RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        ifMatch(req, t);
        ops.move(p, t, new Patch(body));
        return views.task(t);
    }

    @PostMapping("/tasks/{taskId}/duplicate")
    @RequireScope("tasks:write")
    @SuppressWarnings("unchecked")
    public ResponseEntity<Object> duplicate(@PathVariable String projectId, @PathVariable String taskId,
                                            @RequestBody(required = false) JsonNode body) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Task src = ops.find(p, taskId);
        Patch b = new Patch(body);
        Project target = b.has("projectId") && !b.isNull("projectId") ? access.writable(b.str("projectId"), "TASK_CREATE") : access.writable(projectId, "TASK_CREATE");
        boolean sameProject = target.getId().equals(p.getId());
        Map<String, Object> v = views.task(src);
        Map<String, Object> copy = J.obj(
                "title", b.has("title") ? b.requireStr("title") : src.getTitle() + " (copy)",
                "description", src.getDescription(),
                "priority", v.get("priority"),
                "startDate", src.getStartDate() == null ? null : src.getStartDate().toString(),
                "endDate", src.getEndDate() == null ? null : src.getEndDate().toString(),
                "estimate", v.get("estimate"));
        if (b.has("columnId") && !b.isNull("columnId")) copy.put("columnId", b.str("columnId"));
        else if (sameProject) copy.put("columnId", v.get("columnId"));
        if (sameProject) {
            copy.put("assigneeIds", v.get("assigneeIds"));
            copy.put("labelIds", v.get("labelIds"));
            copy.put("drawerId", v.get("drawerId"));
            copy.put("afterTaskId", Ids.enc(Ids.TASK, src.getId()));
            Object cf = v.get("customFields");
            if (cf instanceof Map<?, ?> m && !m.isEmpty()) copy.put("customFields", cf);
            if (copy.get("columnId") != null && !copy.get("columnId").equals(v.get("columnId"))) copy.remove("afterTaskId");
        }
        copy.put("checklist", checklist.findByTaskIdOrderByPositionAscIdAsc(src.getId()).stream().map(i -> i.text).toList());
        Task t = ops.create(target, Patch.of(copy));
        return ResponseEntity.status(201).body(views.task(t));
    }

    @PostMapping("/tasks/{taskId}/archive")
    @RequireScope("tasks:write")
    public Map<String, Object> archive(@PathVariable String projectId, @PathVariable String taskId) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        if (!views.ext(t).archived) ops.update(p, t, Patch.of(J.obj("archived", true)));
        return views.task(t);
    }

    @PostMapping("/tasks/{taskId}/restore")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> restore(@PathVariable String projectId, @PathVariable String taskId) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Long id = Ids.tryDec(Ids.TASK, taskId);
        Task live = null;
        try {
            live = ops.find(p, taskId);
        } catch (ApiException notFound) {
            // falls through to the trash
        }
        if (live != null) {
            if (views.ext(live).archived) ops.update(p, live, Patch.of(J.obj("archived", false)));
            return ResponseEntity.ok(views.task(live));
        }
        if (id == null) throw ApiException.notFound("Task");
        TrashItem item = trash.findFirstByTypeAndOriginalIdOrderByIdDesc("TASK", id)
                .filter(x -> x.projectId.equals(p.getId())).orElseThrow(() -> ApiException.notFound("Task"));
        access.require(p, "TASK_CREATE");
        Task t = ops.restore(p, item);
        Map<String, Object> out = views.task(t);
        out.put("restoredFromId", Ids.enc(Ids.TASK, id));
        return ResponseEntity.status(201).body(out);
    }

    @GetMapping("/tasks/{taskId}/history")
    @RequireScope("tasks:read")
    public Map<String, Object> history(@PathVariable String projectId, @PathVariable String taskId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Long id = Ids.tryDec(Ids.TASK, taskId);
        if (id == null) id = ops.find(p, taskId).getId();
        String subject = Ids.enc(Ids.TASK, id);
        List<ActivityEntry> entries = activityRepo.search(p.getId(), null, null, subject, null, null, null, null, null, PageRequest.of(0, 1000));
        if (entries.isEmpty()) ops.find(p, subject); // 404 for unknown tasks
        ListQuery q = ListQuery.of(req);
        Map<String, Comparator<ActivityEntry>> sorts = Map.of("occurredAt", Comparator.comparing((ActivityEntry a) -> a.occurredAt).thenComparing(a -> a.id));
        List<ActivityEntry> asc = entries.stream().sorted(Comparator.comparing(a -> a.id)).toList();
        return q.page(asc, sorts, a -> activity.toJson(a, false));
    }

    // ---------- bulk ----------

    @PostMapping("/tasks/bulk")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> bulkCreate(@PathVariable String projectId, @RequestParam(defaultValue = "false") boolean dryRun,
                                             @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_CREATE");
        Patch b = new Patch(body);
        List<Patch> items = b.objList("tasks");
        if (items == null || items.isEmpty()) throw ApiException.invalid("tasks", "required", "must contain at least one task");
        if (items.size() > BULK_MAX) throw ApiException.invalid("tasks", "too_many", "at most " + BULK_MAX + " tasks per call");
        boolean atomic = !Boolean.FALSE.equals(b.bool("atomic"));
        List<Object> created = new ArrayList<>();
        List<Object> errors = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            try {
                created.add(views.task(ops.create(p, items.get(i))));
            } catch (ApiException ex) {
                if (atomic) throw ex.with("index", i);
                errors.add(error(i, ex));
            }
        }
        return DryRun.finish(dryRun, errors.isEmpty() ? 201 : 207, J.obj("data", created, "errors", errors));
    }

    private static Map<String, Object> error(int index, ApiException ex) {
        return J.obj("index", index, "status", ex.status(), "code", ex.code(), "detail", ex.getMessage(), "errors", ex.extra().get("errors"));
    }

    @PatchMapping("/tasks/bulk")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> bulkUpdate(@PathVariable String projectId, @RequestParam(defaultValue = "false") boolean dryRun,
                                             @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Patch b = new Patch(body);
        Patch patch = b.obj("patch");
        if (patch == null || !b.get("patch").isObject() || b.get("patch").isEmpty()) throw ApiException.invalid("patch", "required", "must be a non-empty object");
        List<Task> targets = targets(p, b);
        boolean atomic = !Boolean.FALSE.equals(b.bool("atomic"));
        List<Object> updated = new ArrayList<>();
        List<Object> errors = new ArrayList<>();
        for (int i = 0; i < targets.size(); i++) {
            try {
                // each task gets its own copy, since TaskOps reads the patch lazily
                ops.update(p, targets.get(i), new Patch((ObjectNode) b.get("patch").deepCopy()));
                updated.add(views.task(targets.get(i)));
            } catch (ApiException ex) {
                if (atomic) throw ex.with("index", i).with("taskId", Ids.enc(Ids.TASK, targets.get(i).getId()));
                errors.add(error(i, ex));
            }
        }
        return DryRun.finish(dryRun, errors.isEmpty() ? 200 : 207, J.obj("data", updated, "errors", errors, "matched", targets.size()));
    }

    private List<Task> targets(Project p, Patch b) {
        List<Task> out;
        if (b.has("ids")) {
            List<Long> ids = Optional.ofNullable(b.ids("ids", Ids.TASK)).orElse(List.of());
            Map<Long, Task> byId = p.getTasks().stream().collect(Collectors.toMap(Task::getId, t -> t));
            out = new ArrayList<>();
            for (Long id : new LinkedHashSet<>(ids)) {
                Task t = byId.get(id);
                if (t == null) throw ApiException.invalid("ids", "not_found", "task " + Ids.enc(Ids.TASK, id) + " is not in this project");
                out.add(t);
            }
        } else if (b.has("filter") && b.get("filter").isObject()) {
            JsonNode f = b.get("filter");
            out = filter(p, k -> {
                JsonNode n = f.get(k);
                return n == null || n.isNull() ? null : n.asText();
            });
        } else {
            throw ApiException.invalid("ids", "required", "pass `ids` or `filter`");
        }
        if (out.size() > 500) throw ApiException.invalid("filter", "too_many", "matches " + out.size() + " tasks; at most 500 per call");
        return out;
    }

    @PostMapping("/tasks/bulk-delete")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> bulkDelete(@PathVariable String projectId, @RequestParam(defaultValue = "false") boolean dryRun,
                                             @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_DELETE");
        Patch b = new Patch(body);
        if (!b.has("ids")) throw ApiException.invalid("ids", "required", "is required");
        List<Task> list = targets(p, b);
        if (list.size() > BULK_MAX) throw ApiException.invalid("ids", "too_many", "at most " + BULK_MAX + " tasks per call");
        List<String> ids = new ArrayList<>();
        for (Task t : list) {
            ids.add(Ids.enc(Ids.TASK, t.getId()));
            ops.delete(p, t);
        }
        return DryRun.finish(dryRun, 200, J.obj("deleted", ids));
    }

    // ---------- trash ----------

    @GetMapping("/trash")
    @RequireScope("tasks:read")
    public Map<String, Object> trash(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ListQuery q = ListQuery.of(req);
        String type = q.param("type");
        Instant now = Instant.now();
        List<TrashItem> list = trash.findByProjectIdOrderByIdDesc(p.getId()).stream()
                .filter(t -> t.expiresAt == null || t.expiresAt.isAfter(now))
                .filter(t -> type == null || t.type.equalsIgnoreCase(type)).toList();
        Map<String, Comparator<TrashItem>> sorts = Map.of("deletedAt", Comparator.comparing((TrashItem t) -> t.deletedAt));
        return q.page(list, sorts, t -> J.obj(
                "id", Ids.enc("trash", t.id),
                "type", t.type,
                "originalId", Ids.enc(prefix(t.type), t.originalId),
                "label", t.label,
                "deletedAt", t.deletedAt,
                "deletedById", Ids.enc(Ids.USER, t.deletedByUserId),
                "expiresAt", t.expiresAt));
    }

    static String prefix(String type) {
        return switch (type) {
            case "TASK" -> Ids.TASK;
            case "EVENT" -> Ids.EVENT;
            case "ELEMENT" -> Ids.ELEMENT;
            case "BLACKBOARD" -> Ids.BLACKBOARD;
            default -> type.toLowerCase();
        };
    }
}
