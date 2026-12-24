package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskDrawerRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/** All task writes of the API: validation, side tables, activity, notifications and live sync. */
@Service
public class TaskOps {

    private final TaskRepository tasks;
    private final DashboardColumnRepository columns;
    private final TaskDrawerRepository drawers;
    private final ProjectMemberRepository members;
    private final TaskExtRepo taskExt;
    private final LabelRepo labels;
    private final TaskLabelRepo taskLabels;
    private final ChecklistRepo checklist;
    private final CommentRepo comments;
    private final DependencyRepo dependencies;
    private final WatcherRepo watchers;
    private final AttachmentRepo attachments;
    private final TrashRepo trash;
    private final Views views;
    private final Access access;
    private final ActivityService activity;
    private final LiveSync live;
    private final Notifier notifier;
    private final CustomFields customFields;
    @org.springframework.beans.factory.annotation.Autowired private EventTaskLinkRepo links;

    public TaskOps(TaskRepository tasks, DashboardColumnRepository columns, TaskDrawerRepository drawers, ProjectMemberRepository members,
                   TaskExtRepo taskExt, LabelRepo labels, TaskLabelRepo taskLabels, ChecklistRepo checklist,
                   CommentRepo comments, DependencyRepo dependencies, WatcherRepo watchers, AttachmentRepo attachments,
                   TrashRepo trash, Views views, Access access, ActivityService activity, LiveSync live,
                   Notifier notifier, CustomFields customFields) {
        this.tasks = tasks;
        this.columns = columns;
        this.drawers = drawers;
        this.members = members;
        this.taskExt = taskExt;
        this.labels = labels;
        this.taskLabels = taskLabels;
        this.checklist = checklist;
        this.comments = comments;
        this.dependencies = dependencies;
        this.watchers = watchers;
        this.attachments = attachments;
        this.trash = trash;
        this.views = views;
        this.access = access;
        this.activity = activity;
        this.live = live;
        this.notifier = notifier;
        this.customFields = customFields;
    }

    public static String label(Task t, TaskExt e) {
        return "#" + (e == null ? t.getId() : e.number) + " " + t.getTitle();
    }

    public Task find(Project p, String taskId) {
        Long id = Ids.tryDec(Ids.TASK, taskId);
        if (id == null && taskId != null && taskId.matches("\\d+")) {
            // Human-friendly lookup by per-project number: /tasks/42
            id = taskExt.findByProjectIdAndNumber(p.getId(), Long.parseLong(taskId)).map(e -> e.taskId).orElse(null);
        }
        if (id == null) throw ApiException.notFound("Task");
        Long fid = id;
        return tasks.findById(fid).filter(t -> t.getProject().getId().equals(p.getId()))
                .orElseThrow(() -> ApiException.notFound("Task"));
    }

    public DashboardColumn column(Project p, Long columnId, String field) {
        return columns.findById(columnId).filter(c -> c.getProject().getId().equals(p.getId()))
                .orElseThrow(() -> field == null ? ApiException.notFound("Column") : ApiException.invalid(field, "not_found", "refers to a column that is not in this project"));
    }

    public TaskDrawer drawer(Project p, Long drawerId, String field) {
        return drawers.findByIdAndProjectId(drawerId, p.getId())
                .orElseThrow(() -> field == null ? ApiException.notFound("Drawer") : ApiException.invalid(field, "not_found", "refers to a drawer that is not in this project"));
    }

    /** The drawer named by the body's {@code drawerId}, or null for none. */
    private TaskDrawer drawer(Project p, Patch b) {
        Long id = b.id("drawerId", Ids.DRAWER);
        return id == null ? null : drawer(p, id, "drawerId");
    }

    public DashboardColumn defaultColumn(Project p) {
        Object def = views.settings(p).get("defaultColumnId");
        if (def instanceof String s) {
            Long id = Ids.tryDec(Ids.COLUMN, s);
            if (id != null) {
                Optional<DashboardColumn> c = columns.findById(id).filter(x -> x.getProject().getId().equals(p.getId()));
                if (c.isPresent()) return c.get();
            }
        }
        List<DashboardColumn> cols = columns.findByProjectIdOrderByPositionAscIdAsc(p.getId());
        if (cols.isEmpty()) throw ApiException.conflict("The project has no columns; create one first");
        return cols.get(0);
    }

    // ---------- create ----------

    public Task create(Project p, Patch b) {
        ProjectMember author = access.member(p);
        Task t = new Task();
        t.setProject(p);
        t.setAuthor(author);
        t.setTitle(title(b.requireStr("title")));
        t.setDescription(desc(b.str("description")));
        TaskPriority prio = b.enumValue("priority", TaskPriority.class);
        t.setPriority(prio == null ? TaskPriority.MEDIUM : prio);
        DashboardColumn col = b.has("columnId") && !b.isNull("columnId") ? column(p, b.id("columnId", Ids.COLUMN), "columnId") : defaultColumn(p);
        t.setColumn(col);
        t.setDrawer(drawer(p, b));
        t.setStartDate(b.date("startDate"));
        t.setEndDate(b.date("endDate"));
        checkDates(t.getStartDate(), t.getEndDate());
        t.setAssignee(assignee(p, b));
        ColumnWip.check(views, col, 1);
        tasks.save(t);
        p.getTasks().add(t);
        col.getTasks().add(t);

        ProjectExt pe = views.ext(p);
        TaskExt e = new TaskExt();
        e.task = t;
        e.projectId = p.getId();
        e.number = pe.nextTaskNumber++;
        e.estimate = b.num("estimate");
        e.customFields = customFields.validateValues(p, b.obj("customFields"));
        taskExt.save(e);
        e.position = position(p, col, t, b.get("position"), b.id("beforeTaskId", Ids.TASK), b.id("afterTaskId", Ids.TASK));
        if (views.doneColumnIds(p).contains(col.getId())) e.completedAt = Instant.now();

        if (b.has("labelIds")) setLabels(p, t, b.ids("labelIds", Ids.LABEL));
        List<String> items = b.strList("checklist");
        if (items != null) {
            int pos = 0;
            for (String text : items) {
                ChecklistItem i = new ChecklistItem();
                i.taskId = t.getId();
                i.text = text.length() > 1000 ? text.substring(0, 1000) : text;
                i.position = pos++;
                checklist.save(i);
            }
        }
        activity.event("task.created").project(p.getWorkGroup().getId(), p.getId())
                .subject("TASK", Ids.enc(Ids.TASK, t.getId()), label(t, e))
                .data(J.obj("columnId", Ids.enc(Ids.COLUMN, col.getId()))).save();
        if (t.getAssignee() != null) notifyAssigned(p, t, e);
        live.task(t);
        return t;
    }

    private static String title(String s) {
        if (s.length() > 255) throw ApiException.invalid("title", "too_long", "must be at most 255 characters");
        return s;
    }

    private static String desc(String s) {
        if (s != null && s.length() > 5000) throw ApiException.invalid("description", "too_long", "must be at most 5000 characters");
        return s == null ? "" : s;
    }

    private static void checkDates(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) throw ApiException.invalid("endDate", "before_start", "must not be before startDate");
    }

    private ProjectMember assignee(Project p, Patch b) {
        if (b.has("assigneeIds")) {
            List<Long> ids = b.ids("assigneeIds", Ids.MEMBER);
            if (ids == null || ids.isEmpty()) return null;
            if (ids.size() > 1) throw ApiException.invalid("assigneeIds", "too_many", "supports one assignee for now");
            return access.memberInProject(p, ids.get(0), "assigneeIds");
        }
        if (b.has("assigneeId")) {
            Long id = b.id("assigneeId", Ids.MEMBER);
            return id == null ? null : access.memberInProject(p, id, "assigneeId");
        }
        return null;
    }

    private void notifyAssigned(Project p, Task t, TaskExt e) {
        notifier.notify(t.getAssignee().getUser().getId(), access.ctx().userId, "ASSIGNED",
                "You were assigned " + label(t, e), null, p.getId(), "TASK", Ids.enc(Ids.TASK, t.getId()));
    }

    /** Fractional index: top / bottom / a number / before or after a sibling task. */
    private double position(Project p, DashboardColumn col, Task self, com.fasterxml.jackson.databind.JsonNode requested, Long beforeId, Long afterId) {
        List<TaskExt> siblings = new ArrayList<>();
        Map<Long, TaskExt> exts = views.exts(col.getTasks().stream().filter(x -> !x.getId().equals(self.getId())).toList());
        siblings.addAll(exts.values());
        siblings.sort(Comparator.comparing(x -> x.position == null ? 0 : x.position));
        if (beforeId != null || afterId != null) {
            Long anchorId = beforeId != null ? beforeId : afterId;
            int idx = -1;
            for (int i = 0; i < siblings.size(); i++) if (siblings.get(i).taskId.equals(anchorId)) idx = i;
            if (idx < 0) throw ApiException.invalid(beforeId != null ? "beforeTaskId" : "afterTaskId", "not_found", "must be a task in the target column");
            double anchor = siblings.get(idx).position;
            if (beforeId != null) {
                double prev = idx > 0 ? siblings.get(idx - 1).position : anchor - 2048;
                return (prev + anchor) / 2;
            }
            double next = idx < siblings.size() - 1 ? siblings.get(idx + 1).position : anchor + 2048;
            return (anchor + next) / 2;
        }
        if (requested != null && requested.isNumber()) return requested.asDouble();
        if (requested != null && requested.isTextual() && requested.asText().equalsIgnoreCase("top")) {
            return siblings.isEmpty() ? 1024 : siblings.get(0).position - 1024;
        }
        if (requested != null && !requested.isNull() && !(requested.isTextual() && requested.asText().equalsIgnoreCase("bottom"))) {
            throw ApiException.invalid("position", "format", "must be `top`, `bottom` or a number");
        }
        return siblings.isEmpty() ? 1024 : siblings.get(siblings.size() - 1).position + 1024;
    }

    // ---------- update / move ----------

    public Task update(Project p, Task t, Patch b) {
        TaskExt e = views.ext(t);
        Diff d = new Diff();
        if (b.has("title")) { String v = title(b.requireStr("title")); d.put("title", t.getTitle(), v); t.setTitle(v); }
        if (b.has("description")) { String v = desc(b.str("description")); d.put("description", t.getDescription(), v); t.setDescription(v); }
        if (b.has("priority")) {
            TaskPriority v = b.isNull("priority") ? TaskPriority.MEDIUM : b.enumValue("priority", TaskPriority.class);
            d.put("priority", t.getPriority(), v);
            t.setPriority(v);
        }
        if (b.has("startDate")) { LocalDate v = b.date("startDate"); d.put("startDate", t.getStartDate(), v); t.setStartDate(v); }
        if (b.has("endDate")) { LocalDate v = b.date("endDate"); d.put("endDate", t.getEndDate(), v); t.setEndDate(v); }
        checkDates(t.getStartDate(), t.getEndDate());
        ProjectMember previousAssignee = t.getAssignee();
        if (b.has("assigneeIds") || b.has("assigneeId")) {
            ProjectMember a = assignee(p, b);
            d.put("assigneeIds", previousAssignee == null ? null : Ids.enc(Ids.MEMBER, previousAssignee.getId()), a == null ? null : Ids.enc(Ids.MEMBER, a.getId()));
            t.setAssignee(a);
        }
        if (b.has("drawerId")) {
            TaskDrawer v = drawer(p, b);
            d.put("drawerId", t.getDrawer() == null ? null : Ids.enc(Ids.DRAWER, t.getDrawer().getId()), v == null ? null : Ids.enc(Ids.DRAWER, v.getId()));
            t.setDrawer(v);
        }
        if (b.has("estimate")) { Double v = b.num("estimate"); d.put("estimate", e.estimate, v); e.estimate = v; }
        if (b.has("customFields")) {
            String v = customFields.merge(p, e.customFields, b.obj("customFields"), b.isNull("customFields"));
            d.put("customFields", views.readJson(e.customFields), views.readJson(v));
            e.customFields = v;
        }
        if (b.has("labelIds")) {
            List<String> before = taskLabels.findByTaskId(t.getId()).stream().map(x -> Ids.enc(Ids.LABEL, x.labelId)).sorted().toList();
            setLabels(p, t, Optional.ofNullable(b.ids("labelIds", Ids.LABEL)).orElse(List.of()));
            List<String> after = taskLabels.findByTaskId(t.getId()).stream().map(x -> Ids.enc(Ids.LABEL, x.labelId)).sorted().toList();
            d.put("labelIds", before, after);
        }
        if (b.has("archived")) {
            Boolean v = b.bool("archived");
            d.put("archived", e.archived, Boolean.TRUE.equals(v));
            e.archived = Boolean.TRUE.equals(v);
        }
        boolean moved = false;
        if (b.has("columnId") || b.has("position") || b.has("beforeTaskId") || b.has("afterTaskId")) {
            DashboardColumn target = b.has("columnId") && !b.isNull("columnId") ? column(p, b.id("columnId", Ids.COLUMN), "columnId") : t.getColumn();
            moved = applyMove(p, t, e, target, b.get("position"), b.id("beforeTaskId", Ids.TASK), b.id("afterTaskId", Ids.TASK), d);
        }
        e.updatedAt = Instant.now();
        tasks.saveAndFlush(t);
        if (!d.isEmpty()) {
            activity.event(moved && d.map().size() <= 2 ? "task.moved" : "task.updated").project(p.getWorkGroup().getId(), p.getId())
                    .subject("TASK", Ids.enc(Ids.TASK, t.getId()), label(t, e)).changes(d).save();
            notifyWatchers(p, t, e, "Task updated: " + label(t, e));
        }
        if (t.getAssignee() != null && (previousAssignee == null || !previousAssignee.getId().equals(t.getAssignee().getId()))) notifyAssigned(p, t, e);
        live.task(t);
        return t;
    }

    public Task move(Project p, Task t, Patch b) {
        TaskExt e = views.ext(t);
        Long colId = b.id("columnId", Ids.COLUMN);
        if (colId == null) throw ApiException.invalid("columnId", "required", "is required");
        DashboardColumn target = column(p, colId, "columnId");
        Diff d = new Diff();
        applyMove(p, t, e, target, b.get("position"), b.id("beforeTaskId", Ids.TASK), b.id("afterTaskId", Ids.TASK), d);
        e.updatedAt = Instant.now();
        tasks.saveAndFlush(t);
        activity.event("task.moved").project(p.getWorkGroup().getId(), p.getId())
                .subject("TASK", Ids.enc(Ids.TASK, t.getId()), label(t, e)).changes(d).save();
        notifyWatchers(p, t, e, "Task moved to " + target.getName() + ": " + label(t, e));
        live.task(t);
        return t;
    }

    private boolean applyMove(Project p, Task t, TaskExt e, DashboardColumn target, com.fasterxml.jackson.databind.JsonNode pos,
                              Long before, Long after, Diff d) {
        DashboardColumn from = t.getColumn();
        boolean columnChanged = from == null || !from.getId().equals(target.getId());
        if (columnChanged) {
            ColumnWip.check(views, target, 1);
            d.put("columnId", from == null ? null : Ids.enc(Ids.COLUMN, from.getId()), Ids.enc(Ids.COLUMN, target.getId()));
            if (from != null) from.getTasks().remove(t);
            t.setColumn(target);
            target.getTasks().add(t);
            Set<Long> done = views.doneColumnIds(p);
            if (done.contains(target.getId())) {
                if (e.completedAt == null) e.completedAt = Instant.now();
            } else {
                e.completedAt = null;
            }
        }
        double newPos = position(p, target, t, pos == null || pos.isNull() ? null : pos, before, after);
        if (columnChanged || pos != null && !pos.isNull() || before != null || after != null) {
            d.put("position", e.position, newPos);
            e.position = newPos;
        }
        return true;
    }

    public void setLabels(Project p, Task t, List<Long> labelIds) {
        Set<Long> unique = new LinkedHashSet<>(labelIds);
        for (Long id : unique) {
            labels.findById(id).filter(l -> l.projectId.equals(p.getId()))
                    .orElseThrow(() -> ApiException.invalid("labelIds", "not_found", "refers to a label that is not in this project"));
        }
        taskLabels.deleteByTask(t.getId());
        taskLabels.flush();
        for (Long id : unique) {
            TaskLabel tl = new TaskLabel();
            tl.taskId = t.getId();
            tl.labelId = id;
            taskLabels.save(tl);
        }
    }

    public void notifyWatchers(Project p, Task t, TaskExt e, String title) {
        for (TaskWatcher w : watchers.findByTaskId(t.getId())) {
            notifier.notify(w.userId, access.ctx().userId, "WATCHING", title, null, p.getId(), "TASK", Ids.enc(Ids.TASK, t.getId()));
        }
    }

    // ---------- delete / trash ----------

    public Map<String, Object> snapshot(Task t) {
        TaskExt e = views.ext(t);
        return J.obj(
                "task", views.task(t),
                "checklist", checklist.findByTaskIdOrderByPositionAscIdAsc(t.getId()).stream().map(views::checklistItem).toList(),
                "comments", comments.findByTaskIdOrderByIdAsc(t.getId()).stream().map(c -> J.obj("authorMemberId", c.authorMemberId, "body", c.body, "createdAt", c.createdAt)).toList(),
                "attachments", attachments.findByTaskId(t.getId()).stream().map(a -> J.obj("fileId", a.fileId, "url", a.url)).toList(),
                "authorMemberId", t.getAuthor() == null ? null : t.getAuthor().getId(),
                "number", e.number);
    }

    public void delete(Project p, Task t) {
        TaskExt e = views.ext(t);
        TrashItem item = new TrashItem();
        item.projectId = p.getId();
        item.type = "TASK";
        item.originalId = t.getId();
        item.label = label(t, e);
        item.snapshot = views.writeJson(snapshot(t));
        item.deletedByUserId = access.ctx().userId;
        item.expiresAt = Instant.now().plusSeconds(30L * 24 * 3600);
        trash.save(item);
        live.taskDeleted(t);
        activity.event("task.deleted").project(p.getWorkGroup().getId(), p.getId())
                .subject("TASK", Ids.enc(Ids.TASK, t.getId()), label(t, e)).data(J.obj("trashId", Ids.enc("trash", item.id))).save();
        p.getTasks().remove(t);
        if (t.getColumn() != null) t.getColumn().getTasks().remove(t);
        // Child rows are removed explicitly: managed ones still pointing at the task would fail the flush.
        Long tid = t.getId();
        taskLabels.deleteAll(taskLabels.findByTaskId(tid));
        checklist.deleteAll(checklist.findByTaskIdOrderByPositionAscIdAsc(tid));
        comments.deleteAll(comments.findByTaskIdOrderByIdAsc(tid));
        attachments.deleteAll(attachments.findByTaskId(tid));
        dependencies.deleteAll(dependencies.findByTaskId(tid));
        dependencies.deleteAll(dependencies.findByBlockedById(tid));
        watchers.deleteAll(watchers.findByTaskId(tid));
        links.deleteAll(links.findByTaskId(tid));
        views.dropExt(TaskExt.class, tid);
        tasks.delete(t);
        tasks.flush();
    }

    /** Re-creates a deleted task from its trash snapshot (with a new id). */
    @SuppressWarnings("unchecked")
    public Task restore(Project p, TrashItem item) {
        Map<String, Object> snap = (Map<String, Object>) views.readJson(item.snapshot);
        Map<String, Object> task = new LinkedHashMap<>((Map<String, Object>) snap.get("task"));
        String col = (String) task.get("columnId");
        Long colId = col == null ? null : Ids.tryDec(Ids.COLUMN, col);
        if (colId == null || columns.findById(colId).filter(c -> c.getProject().getId().equals(p.getId())).isEmpty()) {
            task.put("columnId", Ids.enc(Ids.COLUMN, defaultColumn(p).getId()));
        }
        Long drawerId = Ids.tryDec(Ids.DRAWER, (String) task.get("drawerId"));
        if (drawerId == null || drawers.findByIdAndProjectId(drawerId, p.getId()).isEmpty()) task.remove("drawerId");
        List<String> labelIds = ((List<String>) task.getOrDefault("labelIds", List.of())).stream()
                .filter(l -> labels.findById(Ids.tryDec(Ids.LABEL, l)).isPresent()).toList();
        List<String> assignees = ((List<String>) task.getOrDefault("assigneeIds", List.of())).stream()
                .filter(a -> members.findById(Ids.tryDec(Ids.MEMBER, a)).filter(m -> m.getProject().getId().equals(p.getId())).isPresent()).toList();
        Map<String, Object> body = J.obj("title", task.get("title"), "description", task.get("description"),
                "priority", task.get("priority"), "columnId", task.get("columnId"), "drawerId", task.get("drawerId"), "startDate", task.get("startDate"),
                "endDate", task.get("endDate"), "assigneeIds", assignees, "labelIds", labelIds, "estimate", task.get("estimate"),
                "position", task.get("position"));
        Task t = create(p, Patch.of(body));
        TaskExt e = views.ext(t);
        Object custom = task.get("customFields");
        if (custom instanceof Map<?, ?> m && !m.isEmpty()) e.customFields = views.writeJson(custom);
        for (Map<String, Object> c : (List<Map<String, Object>>) snap.getOrDefault("checklist", List.of())) {
            ChecklistItem i = new ChecklistItem();
            i.taskId = t.getId();
            i.text = (String) c.get("text");
            i.done = Boolean.TRUE.equals(c.get("done"));
            i.position = ((Number) c.getOrDefault("position", 0)).intValue();
            checklist.save(i);
        }
        for (Map<String, Object> c : (List<Map<String, Object>>) snap.getOrDefault("comments", List.of())) {
            Comment cm = new Comment();
            cm.taskId = t.getId();
            cm.projectId = p.getId();
            cm.authorMemberId = c.get("authorMemberId") == null ? null : ((Number) c.get("authorMemberId")).longValue();
            cm.body = (String) c.get("body");
            comments.save(cm);
        }
        for (Map<String, Object> a : (List<Map<String, Object>>) snap.getOrDefault("attachments", List.of())) {
            TaskAttachment at = new TaskAttachment();
            at.taskId = t.getId();
            at.fileId = a.get("fileId") == null ? null : ((Number) a.get("fileId")).longValue();
            at.url = (String) a.get("url");
            attachments.save(at);
        }
        trash.delete(item);
        activity.event("task.restored").project(p.getWorkGroup().getId(), p.getId())
                .subject("TASK", Ids.enc(Ids.TASK, t.getId()), label(t, e))
                .data(J.obj("restoredFromId", Ids.enc(Ids.TASK, item.originalId))).save();
        return t;
    }

    public List<TaskDependency> blockers(Long taskId) {
        return dependencies.findByTaskId(taskId);
    }
}
