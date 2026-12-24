package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.ProjectMember;
import com.twinchainstudios.ourkanban.model.domain.Task;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Labels, comments, checklists, attachments, dependencies and watchers. */
@RestController
@RequestMapping("/v1/projects/{projectId}")
@Transactional
public class TaskDetailsController {

    private static final Pattern MENTION = Pattern.compile("(?<![\\w@])@([A-Za-z0-9_.-]{2,50})");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");

    private final Access access;
    private final Views views;
    private final TaskOps ops;
    private final LabelRepo labels;
    private final TaskLabelRepo taskLabels;
    private final CommentRepo comments;
    private final CommentReactionRepo reactions;
    private final ChecklistRepo checklist;
    private final AttachmentRepo attachments;
    private final StoredFileRepo files;
    private final FileStore fileStore;
    private final DependencyRepo dependencies;
    private final WatcherRepo watchers;
    private final ActivityService activity;
    private final Notifier notifier;
    private final LiveSync live;

    public TaskDetailsController(Access access, Views views, TaskOps ops, LabelRepo labels, TaskLabelRepo taskLabels,
                                 CommentRepo comments, CommentReactionRepo reactions, ChecklistRepo checklist,
                                 AttachmentRepo attachments, StoredFileRepo files, FileStore fileStore,
                                 DependencyRepo dependencies, WatcherRepo watchers, ActivityService activity,
                                 Notifier notifier, LiveSync live) {
        this.access = access;
        this.views = views;
        this.ops = ops;
        this.labels = labels;
        this.taskLabels = taskLabels;
        this.comments = comments;
        this.reactions = reactions;
        this.checklist = checklist;
        this.attachments = attachments;
        this.files = files;
        this.fileStore = fileStore;
        this.dependencies = dependencies;
        this.watchers = watchers;
        this.activity = activity;
        this.notifier = notifier;
        this.live = live;
    }

    private ActivityService.Builder log(String event, Project p, String type, String id, String label) {
        return activity.event(event).project(p.getWorkGroup().getId(), p.getId()).subject(type, id, label);
    }

    private ActivityService.Builder logTask(String event, Project p, Task t) {
        return log(event, p, "TASK", Ids.enc(Ids.TASK, t.getId()), TaskOps.label(t, views.ext(t)));
    }

    /** Child changes bump the task's updatedAt and push it to open boards. */
    private void touch(Task t) {
        views.ext(t).updatedAt = Instant.now();
        live.task(t);
    }

    // ---------- labels ----------

    private Label label(Project p, String labelId) {
        return labels.findById(Ids.dec(Ids.LABEL, labelId)).filter(l -> l.projectId.equals(p.getId()))
                .orElseThrow(() -> ApiException.notFound("Label"));
    }

    private void checkLabel(Project p, String name, String color, Long self) {
        if (name != null) {
            if (name.length() > 50) throw ApiException.invalid("name", "too_long", "must be at most 50 characters");
            if (labels.findByProjectIdOrderByName(p.getId()).stream().anyMatch(l -> !l.id.equals(self) && l.name.equalsIgnoreCase(name)))
                throw ApiException.invalid("name", "duplicate", "a label with that name already exists");
        }
        if (color != null && !COLOR.matcher(color).matches()) throw ApiException.invalid("color", "format", "must be a hex colour like #EF4444");
    }

    @GetMapping("/labels")
    @RequireScope("tasks:read")
    public Map<String, Object> listLabels(@PathVariable String projectId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        return ListQuery.all(labels.findByProjectIdOrderByName(p.getId()).stream().map(views::label).toList());
    }

    @PostMapping("/labels")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> createLabel(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "LABEL_MANAGE");
        Patch b = new Patch(body);
        String name = b.requireStr("name");
        String color = b.requireStr("color");
        checkLabel(p, name, color, -1L);
        Label l = new Label();
        l.projectId = p.getId();
        l.name = name;
        l.color = color.toUpperCase();
        labels.save(l);
        log("label.created", p, "LABEL", Ids.enc(Ids.LABEL, l.id), name).save();
        return ResponseEntity.status(201).body(views.label(l));
    }

    @PatchMapping("/labels/{labelId}")
    @RequireScope("tasks:write")
    public Map<String, Object> updateLabel(@PathVariable String projectId, @PathVariable String labelId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "LABEL_MANAGE");
        Label l = label(p, labelId);
        Patch b = new Patch(body);
        Diff d = new Diff();
        String name = b.has("name") ? b.requireStr("name") : null;
        String color = b.has("color") ? b.requireStr("color") : null;
        checkLabel(p, name, color, l.id);
        if (name != null) { d.put("name", l.name, name); l.name = name; }
        if (color != null) { d.put("color", l.color, color.toUpperCase()); l.color = color.toUpperCase(); }
        if (!d.isEmpty()) log("label.updated", p, "LABEL", labelId, l.name).changes(d).save();
        return views.label(l);
    }

    @DeleteMapping("/labels/{labelId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Void> deleteLabel(@PathVariable String projectId, @PathVariable String labelId) {
        Project p = access.writable(projectId, "LABEL_MANAGE");
        Label l = label(p, labelId);
        taskLabels.deleteByLabel(l.id);
        // Remove it from the project's default-label settings, if any
        log("label.deleted", p, "LABEL", labelId, l.name).save();
        labels.delete(l);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/tasks/{taskId}/labels")
    @RequireScope("tasks:write")
    public Map<String, Object> setTaskLabels(@PathVariable String projectId, @PathVariable String taskId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        Patch b = new Patch(body);
        if (!b.has("labelIds")) throw ApiException.invalid("labelIds", "required", "is required");
        ops.update(p, t, Patch.of(J.obj("labelIds", Optional.ofNullable(b.strList("labelIds")).orElse(List.of()))));
        return views.task(t);
    }

    // ---------- comments ----------

    private Comment comment(Task t, String commentId) {
        return comments.findById(Ids.dec(Ids.COMMENT, commentId)).filter(c -> c.taskId.equals(t.getId()))
                .orElseThrow(() -> ApiException.notFound("Comment"));
    }

    private Map<String, Object> view(Comment c) {
        return views.comment(c, reactions.findByCommentIdIn(List.of(c.id)));
    }

    private String body(Patch b) {
        String body = b.requireStr("body");
        if (body.isBlank()) throw ApiException.invalid("body", "blank", "must not be blank");
        if (body.length() > 10000) throw ApiException.invalid("body", "too_long", "must be at most 10000 characters");
        return body;
    }

    /** Members mentioned as @username or @displayName (without spaces). */
    private List<ProjectMember> mentions(Project p, String body) {
        Set<String> names = new HashSet<>();
        Matcher m = MENTION.matcher(body);
        while (m.find()) names.add(m.group(1).toLowerCase());
        if (names.isEmpty()) return List.of();
        return p.getMembers().stream().filter(pm -> names.contains(pm.getName().toLowerCase())
                || names.contains(pm.getDisplayName().toLowerCase())).toList();
    }

    @GetMapping("/tasks/{taskId}/comments")
    @RequireScope("tasks:read")
    public Map<String, Object> listComments(@PathVariable String projectId, @PathVariable String taskId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Task t = ops.find(p, taskId);
        List<Comment> list = comments.findByTaskIdOrderByIdAsc(t.getId());
        List<CommentReaction> rs = list.isEmpty() ? List.of() : reactions.findByCommentIdIn(list.stream().map(c -> c.id).toList());
        Map<String, Comparator<Comment>> sorts = Map.of("createdAt", Comparator.comparing((Comment c) -> c.id));
        return ListQuery.of(req).page(list, sorts, c -> views.comment(c, rs));
    }

    @PostMapping("/tasks/{taskId}/comments")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> createComment(@PathVariable String projectId, @PathVariable String taskId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "COMMENT_CREATE");
        Task t = ops.find(p, taskId);
        Patch b = new Patch(body);
        ProjectMember me = access.member(p);
        Comment c = new Comment();
        c.taskId = t.getId();
        c.projectId = p.getId();
        c.authorMemberId = me.getId();
        c.body = body(b);
        Long parent = b.id("parentId", Ids.COMMENT);
        if (parent != null) {
            Comment pc = comments.findById(parent).filter(x -> x.taskId.equals(t.getId()))
                    .orElseThrow(() -> ApiException.invalid("parentId", "not_found", "must be a comment on this task"));
            c.parentId = pc.parentId != null ? pc.parentId : pc.id; // one level of threading
        }
        List<ProjectMember> mentioned = mentions(p, c.body);
        c.mentions = J.joinCsv(mentioned.stream().map(ProjectMember::getId).toList());
        comments.save(c);
        touch(t);
        TaskExt e = views.ext(t);
        logTask("comment.created", p, t).data(J.obj("commentId", Ids.enc(Ids.COMMENT, c.id))).save();
        Long actor = access.ctx().userId;
        Set<Long> notified = new HashSet<>();
        for (ProjectMember m : mentioned) {
            if (!m.isPlaceholder() && notified.add(m.accountId()) && !m.belongsTo(actor)) {
                notifier.notify(m.accountId(), actor, "MENTION", me.getDisplayName() + " mentioned you on " + TaskOps.label(t, e),
                        excerpt(c.body), p.getId(), "TASK", Ids.enc(Ids.TASK, t.getId()));
            }
        }
        for (TaskWatcher w : watchers.findByTaskId(t.getId())) {
            if (notified.add(w.userId) && !w.userId.equals(actor)) {
                notifier.notify(w.userId, actor, "COMMENT", me.getDisplayName() + " commented on " + TaskOps.label(t, e),
                        excerpt(c.body), p.getId(), "TASK", Ids.enc(Ids.TASK, t.getId()));
            }
        }
        if (t.getAssignee() != null && !t.getAssignee().isPlaceholder() && notified.add(t.getAssignee().accountId())
                && !t.getAssignee().belongsTo(actor)) {
            notifier.notify(t.getAssignee().accountId(), actor, "COMMENT", me.getDisplayName() + " commented on " + TaskOps.label(t, e),
                    excerpt(c.body), p.getId(), "TASK", Ids.enc(Ids.TASK, t.getId()));
        }
        return ResponseEntity.status(201).body(view(c));
    }

    private static String excerpt(String s) {
        return s.length() <= 200 ? s : s.substring(0, 197) + "...";
    }

    @PatchMapping("/tasks/{taskId}/comments/{commentId}")
    @RequireScope("tasks:write")
    public Map<String, Object> updateComment(@PathVariable String projectId, @PathVariable String taskId,
                                             @PathVariable String commentId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "COMMENT_CREATE");
        Task t = ops.find(p, taskId);
        Comment c = comment(t, commentId);
        if (!access.member(p).getId().equals(c.authorMemberId)) throw ApiException.forbidden("You can only edit your own comments");
        Patch b = new Patch(body);
        String v = body(b);
        Diff d = new Diff();
        d.put("body", c.body, v);
        c.body = v;
        c.mentions = J.joinCsv(mentions(p, v).stream().map(ProjectMember::getId).toList());
        c.editedAt = c.updatedAt = Instant.now();
        logTask("comment.updated", p, t).changes(d).data(J.obj("commentId", commentId)).save();
        return view(c);
    }

    @DeleteMapping("/tasks/{taskId}/comments/{commentId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Void> deleteComment(@PathVariable String projectId, @PathVariable String taskId, @PathVariable String commentId) {
        Project p = access.writable(projectId, "PROJECT_VIEW");
        Task t = ops.find(p, taskId);
        Comment c = comment(t, commentId);
        boolean own = access.member(p).getId().equals(c.authorMemberId);
        if (!own && !p.getWorkGroup().isLeader(access.ctx().userId)) access.require(p, "TASK_DELETE");
        reactions.deleteAll(reactions.findByCommentIdIn(List.of(c.id)));
        for (Comment reply : comments.findByTaskIdOrderByIdAsc(t.getId())) {
            if (c.id.equals(reply.parentId)) reply.parentId = null;
        }
        logTask("comment.deleted", p, t).data(J.obj("commentId", commentId, "body", excerpt(c.body))).save();
        comments.delete(c);
        touch(t);
        return ResponseEntity.noContent().build();
    }

    private static String emoji(String raw) {
        String e = raw == null ? "" : raw.trim();
        if (e.isEmpty() || e.length() > 32 || e.codePoints().anyMatch(Character::isWhitespace))
            throw ApiException.invalid("emoji", "format", "must be a single emoji or a short name like thumbs_up");
        return e;
    }

    @PutMapping("/tasks/{taskId}/comments/{commentId}/reactions/{emoji}")
    @RequireScope("tasks:write")
    public Map<String, Object> react(@PathVariable String projectId, @PathVariable String taskId,
                                     @PathVariable String commentId, @PathVariable("emoji") String raw) {
        Project p = access.writable(projectId, "COMMENT_CREATE");
        Task t = ops.find(p, taskId);
        Comment c = comment(t, commentId);
        String e = emoji(raw);
        Long me = access.member(p).getId();
        if (reactions.findByCommentIdAndMemberIdAndEmoji(c.id, me, e).isEmpty()) {
            CommentReaction r = new CommentReaction();
            r.commentId = c.id;
            r.memberId = me;
            r.emoji = e;
            reactions.save(r);
            logTask("comment.reacted", p, t).data(J.obj("commentId", commentId, "emoji", e)).save();
        }
        return view(c);
    }

    @DeleteMapping("/tasks/{taskId}/comments/{commentId}/reactions/{emoji}")
    @RequireScope("tasks:write")
    public Map<String, Object> unreact(@PathVariable String projectId, @PathVariable String taskId,
                                       @PathVariable String commentId, @PathVariable("emoji") String raw) {
        Project p = access.writable(projectId, "COMMENT_CREATE");
        Task t = ops.find(p, taskId);
        Comment c = comment(t, commentId);
        reactions.findByCommentIdAndMemberIdAndEmoji(c.id, access.member(p).getId(), emoji(raw)).ifPresent(reactions::delete);
        reactions.flush();
        return view(c);
    }

    // ---------- checklist ----------

    private ChecklistItem item(Task t, String itemId) {
        return checklist.findById(Ids.dec(Ids.CHECKLIST, itemId)).filter(i -> i.taskId.equals(t.getId()))
                .orElseThrow(() -> ApiException.notFound("Checklist item"));
    }

    private static String text(Patch b) {
        String v = b.requireStr("text");
        if (v.isBlank()) throw ApiException.invalid("text", "blank", "must not be blank");
        if (v.length() > 1000) throw ApiException.invalid("text", "too_long", "must be at most 1000 characters");
        return v;
    }

    private void renumber(List<ChecklistItem> list) {
        for (int i = 0; i < list.size(); i++) list.get(i).position = i;
        checklist.saveAll(list);
    }

    @GetMapping("/tasks/{taskId}/checklist")
    @RequireScope("tasks:read")
    public Map<String, Object> listChecklist(@PathVariable String projectId, @PathVariable String taskId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Task t = ops.find(p, taskId);
        return ListQuery.all(checklist.findByTaskIdOrderByPositionAscIdAsc(t.getId()).stream().map(views::checklistItem).toList());
    }

    @PostMapping("/tasks/{taskId}/checklist")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> createChecklistItem(@PathVariable String projectId, @PathVariable String taskId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        Patch b = new Patch(body);
        List<ChecklistItem> list = new ArrayList<>(checklist.findByTaskIdOrderByPositionAscIdAsc(t.getId()));
        if (list.size() >= 200) throw ApiException.conflict("A task can have at most 200 checklist items");
        ChecklistItem i = new ChecklistItem();
        i.taskId = t.getId();
        i.text = text(b);
        i.done = Boolean.TRUE.equals(b.bool("done"));
        Long assignee = b.id("assigneeId", Ids.MEMBER);
        if (assignee != null) i.assigneeMemberId = access.memberInProject(p, assignee, "assigneeId").getId();
        checklist.save(i);
        Integer pos = b.integer("position");
        list.add(pos == null ? list.size() : Math.max(0, Math.min(pos, list.size())), i);
        renumber(list);
        touch(t);
        logTask("checklist.created", p, t).data(J.obj("itemId", Ids.enc(Ids.CHECKLIST, i.id), "text", i.text)).save();
        return ResponseEntity.status(201).body(views.checklistItem(i));
    }

    @PatchMapping("/tasks/{taskId}/checklist/{itemId}")
    @RequireScope("tasks:write")
    public Map<String, Object> updateChecklistItem(@PathVariable String projectId, @PathVariable String taskId,
                                                   @PathVariable String itemId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        ChecklistItem i = item(t, itemId);
        Patch b = new Patch(body);
        Diff d = new Diff();
        if (b.has("text")) { String v = text(b); d.put("text", i.text, v); i.text = v; }
        if (b.has("done")) { boolean v = Boolean.TRUE.equals(b.bool("done")); d.put("done", i.done, v); i.done = v; }
        if (b.has("assigneeId")) {
            Long a = b.id("assigneeId", Ids.MEMBER);
            Long v = a == null ? null : access.memberInProject(p, a, "assigneeId").getId();
            d.put("assigneeId", Ids.enc(Ids.MEMBER, i.assigneeMemberId), Ids.enc(Ids.MEMBER, v));
            i.assigneeMemberId = v;
        }
        if (b.has("position")) {
            Integer pos = b.integer("position");
            if (pos == null) throw ApiException.invalid("position", "required", "cannot be null");
            List<ChecklistItem> list = new ArrayList<>(checklist.findByTaskIdOrderByPositionAscIdAsc(t.getId()));
            list.removeIf(x -> x.id.equals(i.id));
            list.add(Math.max(0, Math.min(pos, list.size())), i);
            d.put("position", i.position, list.indexOf(i));
            renumber(list);
        }
        if (!d.isEmpty()) {
            touch(t);
            logTask("checklist.updated", p, t).changes(d).data(J.obj("itemId", itemId)).save();
        }
        return views.checklistItem(i);
    }

    @DeleteMapping("/tasks/{taskId}/checklist/{itemId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Void> deleteChecklistItem(@PathVariable String projectId, @PathVariable String taskId, @PathVariable String itemId) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        ChecklistItem i = item(t, itemId);
        logTask("checklist.deleted", p, t).data(J.obj("itemId", itemId, "text", i.text)).save();
        checklist.delete(i);
        checklist.flush();
        List<ChecklistItem> rest = new ArrayList<>(checklist.findByTaskIdOrderByPositionAscIdAsc(t.getId()));
        renumber(rest);
        touch(t);
        return ResponseEntity.noContent().build();
    }

    // ---------- attachments ----------

    private Map<String, Object> view(TaskAttachment a) {
        StoredFile f = a.fileId == null ? null : files.findById(a.fileId).orElse(null);
        return J.obj(
                "id", Ids.enc(Ids.ATTACHMENT, a.id),
                "taskId", Ids.enc(Ids.TASK, a.taskId),
                "type", f != null ? "FILE" : "LINK",
                "fileId", Ids.enc(Ids.FILE, a.fileId),
                "file", f == null ? null : fileStore.view(f),
                "url", f != null ? fileStore.signedUrl(f) : a.url,
                "name", f != null ? f.name : a.url,
                "addedById", Ids.enc(Ids.USER, a.addedByUserId),
                "addedByMemberId", Ids.enc(Ids.MEMBER, a.addedByMemberId),
                "createdAt", a.createdAt);
    }

    @GetMapping("/tasks/{taskId}/attachments")
    @RequireScope("tasks:read")
    public Map<String, Object> listAttachments(@PathVariable String projectId, @PathVariable String taskId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Task t = ops.find(p, taskId);
        return ListQuery.all(attachments.findByTaskId(t.getId()).stream().map(this::view).toList());
    }

    @PostMapping("/tasks/{taskId}/attachments")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> attach(@PathVariable String projectId, @PathVariable String taskId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        Patch b = new Patch(body);
        Long fileId = b.id("fileId", Ids.FILE);
        String url = b.str("url", 2000);
        if ((fileId == null) == (url == null)) throw ApiException.invalid("fileId", "one_of", "pass exactly one of fileId or url");
        TaskAttachment a = new TaskAttachment();
        a.taskId = t.getId();
        a.addedByUserId = access.ctx().userId;
        if (fileId != null) {
            StoredFile f = files.findById(fileId).orElseThrow(() -> ApiException.invalid("fileId", "not_found", "file not found"));
            boolean visible = p.getId().equals(f.projectId) || f.projectId == null && access.ctx().userId.equals(f.ownerUserId);
            if (!visible) throw ApiException.invalid("fileId", "not_found", "file not found");
            if (f.projectId == null) { // attaching adopts a personal upload into the project
                f.projectId = p.getId();
                f.expiresAt = null;
            }
            a.fileId = f.id;
        } else {
            try {
                URI u = URI.create(url);
                if (!"https".equalsIgnoreCase(u.getScheme()) && !"http".equalsIgnoreCase(u.getScheme()) || u.getHost() == null) throw new IllegalArgumentException();
            } catch (IllegalArgumentException ex) {
                throw ApiException.invalid("url", "format", "must be an http(s) URL");
            }
            a.url = url;
        }
        if (attachments.findByTaskId(t.getId()).size() >= 100) throw ApiException.conflict("A task can have at most 100 attachments");
        attachments.save(a);
        touch(t);
        logTask("attachment.created", p, t).data(J.obj("attachmentId", Ids.enc(Ids.ATTACHMENT, a.id), "fileId", Ids.enc(Ids.FILE, a.fileId), "url", a.url)).save();
        return ResponseEntity.status(201).body(view(a));
    }

    @DeleteMapping("/tasks/{taskId}/attachments/{attachmentId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Void> detach(@PathVariable String projectId, @PathVariable String taskId, @PathVariable String attachmentId) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        TaskAttachment a = attachments.findById(Ids.dec(Ids.ATTACHMENT, attachmentId)).filter(x -> x.taskId.equals(t.getId()))
                .orElseThrow(() -> ApiException.notFound("Attachment"));
        logTask("attachment.deleted", p, t).data(J.obj("attachmentId", attachmentId, "fileId", Ids.enc(Ids.FILE, a.fileId), "url", a.url)).save();
        attachments.delete(a);
        touch(t);
        return ResponseEntity.noContent().build();
    }

    // ---------- dependencies ----------

    @GetMapping("/tasks/{taskId}/dependencies")
    @RequireScope("tasks:read")
    public Map<String, Object> listDependencies(@PathVariable String projectId, @PathVariable String taskId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Task t = ops.find(p, taskId);
        Set<Long> done = views.doneColumnIds(p);
        List<Object> blockedBy = dependencies.findByTaskId(t.getId()).stream().map(d -> summary(views.taskRef(d.blockedById), done)).toList();
        List<Object> blocking = dependencies.findByBlockedById(t.getId()).stream().map(d -> summary(views.taskRef(d.taskId), done)).toList();
        return J.obj("blockedBy", blockedBy, "blocking", blocking,
                "isBlocked", blockedBy.stream().anyMatch(o -> "OPEN".equals(((Map<?, ?>) o).get("status"))));
    }

    private Object summary(Task t, Set<Long> done) {
        if (t == null) return null;
        TaskExt e = views.ext(t);
        return J.obj("id", Ids.enc(Ids.TASK, t.getId()), "number", e.number, "title", t.getTitle(),
                "status", t.getColumn() != null && done.contains(t.getColumn().getId()) ? "DONE" : "OPEN");
    }

    @PostMapping("/tasks/{taskId}/dependencies")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> addDependency(@PathVariable String projectId, @PathVariable String taskId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        Patch b = new Patch(body);
        String blockerRef = b.requireStr("blockedByTaskId");
        Task blocker;
        try {
            blocker = ops.find(p, blockerRef);
        } catch (ApiException ex) {
            throw ApiException.invalid("blockedByTaskId", "not_found", "must be a task in this project");
        }
        if (blocker.getId().equals(t.getId())) throw ApiException.invalid("blockedByTaskId", "self", "a task cannot block itself");
        if (dependencies.findByTaskIdAndBlockedById(t.getId(), blocker.getId()).isEmpty()) {
            if (reaches(blocker.getId(), t.getId())) {
                throw new ApiException(409, "dependency_cycle", "That dependency would create a cycle");
            }
            TaskDependency d = new TaskDependency();
            d.taskId = t.getId();
            d.blockedById = blocker.getId();
            dependencies.save(d);
            touch(t);
            logTask("dependency.created", p, t).data(J.obj("blockedByTaskId", Ids.enc(Ids.TASK, blocker.getId()))).save();
        }
        return ResponseEntity.status(201).body(listDependencies(projectId, taskId));
    }

    /** True when {@code from} is (transitively) blocked by {@code target}. */
    private boolean reaches(Long from, Long target) {
        Deque<Long> stack = new ArrayDeque<>(List.of(from));
        Set<Long> seen = new HashSet<>();
        while (!stack.isEmpty()) {
            Long cur = stack.pop();
            if (cur.equals(target)) return true;
            if (!seen.add(cur)) continue;
            for (TaskDependency d : dependencies.findByTaskId(cur)) stack.push(d.blockedById);
        }
        return false;
    }

    @DeleteMapping("/tasks/{taskId}/dependencies/{blockedByTaskId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Void> removeDependency(@PathVariable String projectId, @PathVariable String taskId, @PathVariable String blockedByTaskId) {
        Project p = access.writable(projectId, "TASK_EDIT");
        Task t = ops.find(p, taskId);
        Long blocker = Ids.dec(Ids.TASK, blockedByTaskId);
        TaskDependency d = dependencies.findByTaskIdAndBlockedById(t.getId(), blocker).orElseThrow(() -> ApiException.notFound("Dependency"));
        dependencies.delete(d);
        touch(t);
        logTask("dependency.deleted", p, t).data(J.obj("blockedByTaskId", blockedByTaskId)).save();
        return ResponseEntity.noContent().build();
    }

    // ---------- watchers ----------

    @PutMapping("/tasks/{taskId}/watchers/me")
    @RequireScope("tasks:read")
    public Map<String, Object> watch(@PathVariable String projectId, @PathVariable String taskId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Task t = ops.find(p, taskId);
        Long me = access.ctx().userId;
        if (watchers.findByTaskIdAndUserId(t.getId(), me).isEmpty()) {
            TaskWatcher w = new TaskWatcher();
            w.taskId = t.getId();
            w.userId = me;
            watchers.save(w);
        }
        return J.obj("taskId", Ids.enc(Ids.TASK, t.getId()), "watching", true, "watcherCount", watchers.findByTaskId(t.getId()).size());
    }

    @DeleteMapping("/tasks/{taskId}/watchers/me")
    @RequireScope("tasks:read")
    public ResponseEntity<Void> unwatch(@PathVariable String projectId, @PathVariable String taskId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Task t = ops.find(p, taskId);
        watchers.findByTaskIdAndUserId(t.getId(), access.ctx().userId).ifPresent(watchers::delete);
        return ResponseEntity.noContent().build();
    }
}
