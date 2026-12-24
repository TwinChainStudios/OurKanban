package com.twinchainstudios.ourkanban.api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.twinchainstudios.ourkanban.api.core.ApiContext;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.auth.WorkGroupJoin;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Maps entities to their public JSON shape, creating API-side extension rows on demand. */
@Service
public class Views {

    private final ObjectMapper mapper;
    private final ProjectExtRepo projectExt;
    private final ColumnExtRepo columnExt;
    private final TaskExtRepo taskExt;
    private final EventExtRepo eventExt;
    private final WorkGroupExtRepo groupExt;
    private final MemberExtRepo memberExt;
    private final TaskLabelRepo taskLabels;
    private final CommentRepo comments;
    private final ChecklistRepo checklist;
    private final AttachmentRepo attachments;
    private final DependencyRepo dependencies;
    private final AttendeeRepo attendees;
    private final EventTaskLinkRepo eventTasks;
    private final TaskRepository tasks;
    private final ProjectMemberRepository members;
    private final Access access;

    public Views(ObjectMapper mapper, ProjectExtRepo projectExt, ColumnExtRepo columnExt, TaskExtRepo taskExt,
                 EventExtRepo eventExt, WorkGroupExtRepo groupExt, MemberExtRepo memberExt, TaskLabelRepo taskLabels,
                 CommentRepo comments, ChecklistRepo checklist, AttachmentRepo attachments, DependencyRepo dependencies,
                 AttendeeRepo attendees, EventTaskLinkRepo eventTasks, TaskRepository tasks,
                 ProjectMemberRepository members, Access access) {
        this.mapper = mapper;
        this.projectExt = projectExt;
        this.columnExt = columnExt;
        this.taskExt = taskExt;
        this.eventExt = eventExt;
        this.groupExt = groupExt;
        this.memberExt = memberExt;
        this.taskLabels = taskLabels;
        this.comments = comments;
        this.checklist = checklist;
        this.attachments = attachments;
        this.dependencies = dependencies;
        this.attendees = attendees;
        this.eventTasks = eventTasks;
        this.tasks = tasks;
        this.members = members;
        this.access = access;
    }

    @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager em;

    /**
     * Removes the side-table row of an object that is about to be deleted. A managed ext row
     * (it shares its id with the object through @MapsId) would otherwise silently cancel the
     * object's deletion at flush time.
     */
    public void dropExt(Class<?> extType, Long id) {
        Object e = em.find(extType, id);
        if (e != null) em.remove(e);
    }

    /** Writes pending changes and empties the persistence context, before deleting a whole tree. */
    public void flushAndClear() {
        em.flush();
        em.clear();
    }

    // ---------- JSON helpers ----------

    public Object readJson(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return mapper.readValue(json, Object.class);
        } catch (Exception e) {
            return null;
        }
    }

    public String writeJson(Object value) {
        if (value == null) return null;
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- dates ----------

    /**
     * The last change to an object, in its own row or in its extension row. An extension row is
     * often added when the object is first read; until it is edited its date means nothing.
     */
    public static Instant updatedAt(Timestamped o, Instant extAdded, Instant extUpdated) {
        Instant own = o.getUpdatedAt() != null ? o.getUpdatedAt() : o.getCreatedAt();
        boolean edited = extAdded != null && extUpdated != null && extUpdated.isAfter(extAdded.plusSeconds(1));
        return edited && (own == null || extUpdated.isAfter(own)) ? extUpdated : own;
    }

    public static Instant updatedAt(Task t, TaskExt e) {
        return updatedAt(t, e.createdAt, e.updatedAt);
    }

    // ---------- extension rows ----------

    public WorkGroupExt ext(WorkGroup g) {
        return groupExt.findById(g.getId()).orElseGet(() -> {
            WorkGroupExt e = new WorkGroupExt();
            e.workGroup = g;
            return groupExt.save(e);
        });
    }

    public ProjectExt ext(Project p) {
        return access.projectExt(p);
    }

    public ColumnExt ext(DashboardColumn c) {
        return columnExt.findById(c.getId()).orElseGet(() -> {
            ColumnExt e = new ColumnExt();
            e.column = c;
            return columnExt.save(e);
        });
    }

    public TaskExt ext(Task t) {
        return taskExt.findById(t.getId()).orElseGet(() -> newTaskExt(t));
    }

    private TaskExt newTaskExt(Task t) {
        ProjectExt pe = ext(t.getProject());
        TaskExt e = new TaskExt();
        e.task = t;
        e.projectId = t.getProject().getId();
        e.number = pe.nextTaskNumber++;
        e.position = t.getId() * 1024.0;
        return taskExt.save(e);
    }

    /** Extension rows for many tasks at once, creating the missing ones. */
    public Map<Long, TaskExt> exts(Collection<Task> list) {
        if (list.isEmpty()) return Map.of();
        Map<Long, TaskExt> out = taskExt.findByTaskIdIn(list.stream().map(Task::getId).toList()).stream()
                .collect(Collectors.toMap(e -> e.taskId, Function.identity()));
        list.stream().sorted(Comparator.comparing(Task::getId)).forEach(t -> {
            if (!out.containsKey(t.getId())) out.put(t.getId(), newTaskExt(t));
        });
        return out;
    }

    public EventExt ext(Event ev) {
        return eventExt.findById(ev.getId()).orElseGet(() -> {
            EventExt e = new EventExt();
            e.event = ev;
            return eventExt.save(e);
        });
    }

    public MemberExt ext(ProjectMember m) {
        return memberExt.findById(m.getId()).orElseGet(() -> {
            MemberExt e = new MemberExt();
            e.member = m;
            return memberExt.save(e);
        });
    }

    // ---------- users & groups ----------

    public Map<String, Object> publicUser(User u) {
        if (u == null) return null;
        return J.obj("id", Ids.enc(Ids.USER, u.getId()), "username", u.getUsername(), "avatarUrl", u.getProfilePicture());
    }

    public Map<String, Object> me(User u, UserPreferences prefs) {
        List<String> providers = new ArrayList<>();
        if (u.isLocalPasswordSet() || u.getProvider() == com.twinchainstudios.ourkanban.model.auth.AuthProvider.LOCAL) providers.add("LOCAL");
        if (u.getProviderId() != null) providers.add("GOOGLE");
        return J.obj(
                "id", Ids.enc(Ids.USER, u.getId()),
                "username", u.getUsername(),
                "email", u.getEmail(),
                "emailVerified", u.isEmailVerified(),
                "avatarUrl", u.getProfilePicture(),
                "avatarColor", avatarColor(u.getUsername()),
                "authProviders", providers,
                "locale", prefs == null ? null : prefs.locale,
                "timeZone", prefs == null ? "UTC" : Objects.requireNonNullElse(prefs.timeZone, "UTC"),
                "deletionScheduledAt", prefs == null ? null : prefs.deletionScheduledAt);
    }

    /** Same palette rule as the web app (frontend/src/lib/avatarColor.ts). */
    public static String avatarColor(String username) {
        String[] palette = {"#ef4444", "#f97316", "#eab308", "#22c55e", "#14b8a6", "#3b82f6", "#8b5cf6", "#ec4899"};
        int h = 0;
        for (char c : (username == null ? "" : username).toCharArray()) h = (h * 31 + c) | 0;
        return palette[Math.abs(h % palette.length)];
    }

    public Map<String, Object> workGroup(WorkGroup g) {
        WorkGroupExt e = ext(g);
        Long me = ApiContext.require().userId;
        return J.obj(
                "id", Ids.enc(Ids.WORKGROUP, g.getId()),
                "name", g.getName(),
                "description", e.description,
                "leaderId", Ids.enc(Ids.USER, g.getLeader() == null ? null : g.getLeader().getId()),
                "memberCount", g.getUsers().size(),
                "projectCount", g.getProjects().size(),
                "myRole", g.isLeader(me) ? "LEADER" : "MEMBER",
                "createdAt", g.getCreatedAt(),
                "updatedAt", updatedAt(g, e.createdAt, e.updatedAt));
    }

    public static String invitationStatus(WorkGroupJoin j, InvitationExt e) {
        String s = switch (j.getStatus()) {
            case REJECTED -> "DECLINED";
            case CANCELED -> "REVOKED";
            default -> j.getStatus().name();
        };
        if (s.equals("PENDING") && e != null && e.expiresAt != null && e.expiresAt.isBefore(Instant.now())) return "EXPIRED";
        return s;
    }

    public Map<String, Object> invitation(WorkGroupJoin j, InvitationExt e) {
        return J.obj(
                "id", Ids.enc(Ids.INVITATION, j.getId()),
                "workGroupId", Ids.enc(Ids.WORKGROUP, j.getWorkGroup().getId()),
                "workGroupName", j.getWorkGroup().getName(),
                "invitee", publicUser(j.getUser()),
                "invitedBy", publicUser(j.getInvitedBy()),
                "status", invitationStatus(j, e),
                "message", e == null ? null : e.message,
                "createdAt", utc(j.getCreatedAt()),
                "respondedAt", utc(j.getRespondedAt()),
                "expiresAt", e == null ? null : e.expiresAt);
    }

    public static Instant utc(java.time.LocalDateTime t) {
        return t == null ? null : t.toInstant(ZoneOffset.UTC);
    }

    // ---------- projects ----------

    public Map<String, Object> project(Project p) {
        ProjectExt e = ext(p);
        List<Task> all = p.getTasks();
        Set<Long> doneColumns = doneColumnIds(p);
        long open = all.stream().filter(t -> t.getColumn() == null || !doneColumns.contains(t.getColumn().getId())).count();
        return J.obj(
                "id", Ids.enc(Ids.PROJECT, p.getId()),
                "workGroupId", Ids.enc(Ids.WORKGROUP, p.getWorkGroup().getId()),
                "name", p.getName(),
                "description", e.description,
                "color", e.color,
                "activeThemeId", Ids.enc(Ids.THEME, e.activeThemeId),
                "archived", e.archived,
                "settings", settings(p),
                "counts", J.obj("tasks", all.size(), "openTasks", open, "members", p.getMembers().stream().filter(m -> !m.isPlaceholder()).count(), "events", p.getEvents().size()),
                "version", e.revision,
                "createdAt", p.getCreatedAt(),
                "updatedAt", updatedAt(p, e.createdAt, e.updatedAt));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> settings(Project p) {
        Object s = readJson(ext(p).settings);
        Map<String, Object> out = J.obj("defaultColumnId", null, "wipLimitsEnabled", false, "allowGuestComments", false, "estimateUnit", "POINTS");
        if (s instanceof Map<?, ?> m) out.putAll((Map<String, Object>) m);
        return out;
    }

    /** Columns flagged done, or the last column when none is flagged (the app's "DONE" column). */
    public Set<Long> doneColumnIds(Project p) {
        List<DashboardColumn> cols = p.getColumns().stream().sorted(Comparator.comparingInt(DashboardColumn::getPosition)).toList();
        if (cols.isEmpty()) return Set.of();
        Map<Long, ColumnExt> exts = columnExt.findByColumnIdIn(cols.stream().map(DashboardColumn::getId).toList()).stream()
                .collect(Collectors.toMap(c -> c.columnId, Function.identity()));
        Set<Long> flagged = new HashSet<>();
        boolean anyExplicit = false;
        for (DashboardColumn c : cols) {
            ColumnExt ce = exts.get(c.getId());
            if (ce != null && ce.done != null) {
                anyExplicit = true;
                if (ce.done) flagged.add(c.getId());
            }
        }
        if (!anyExplicit) flagged.add(cols.get(cols.size() - 1).getId());
        return flagged;
    }

    // ---------- members & roles ----------

    public Map<String, Object> member(ProjectMember m) {
        MemberExt e = ext(m);
        return J.obj(
                "id", Ids.enc(Ids.MEMBER, m.getId()),
                "user", publicUser(m.getUser()),
                "placeholder", m.isPlaceholder(),
                "displayName", m.getDisplayName(),
                "avatarUrl", e.avatarUrl != null || m.isPlaceholder() ? e.avatarUrl : m.getUser().getProfilePicture(),
                "roleIds", m.getRoles().stream().map(r -> Ids.enc(Ids.ROLE, r.getId())).sorted().toList(),
                "isLeader", m.getProject().getWorkGroup().isLeader(m.accountId()),
                "permissions", access.memberPermissions(m).stream().sorted().toList(),
                "joinedAt", m.getCreatedAt());
    }

    public Map<String, Object> role(Role r) {
        return J.obj(
                "id", Ids.enc(Ids.ROLE, r.getId()),
                "name", r.getName(),
                "permissions", r.getPermissions().stream().map(Permission::getCode).sorted().toList(),
                "system", Perms.SYSTEM_ROLES.containsKey(r.getName()),
                "memberCount", r.getMembers().size());
    }

    // ---------- columns ----------

    public Map<String, Object> column(DashboardColumn c, Set<Long> doneIds) {
        ColumnExt e = ext(c);
        return J.obj(
                "id", Ids.enc(Ids.COLUMN, c.getId()),
                "name", c.getName(),
                "position", c.getPosition(),
                "color", e.color,
                "wipLimit", e.wipLimit,
                "isDone", doneIds.contains(c.getId()),
                "taskCount", c.getTasks().size(),
                "version", e.revision);
    }

    // ---------- drawers ----------

    public Map<String, Object> drawer(TaskDrawer d) {
        return drawer(d, doneColumnIds(d.getProject()));
    }

    /** A project's drawers in order. */
    public List<Map<String, Object>> drawers(Project p) {
        Set<Long> done = doneColumnIds(p);
        return p.getDrawers().stream()
                .sorted(Comparator.comparingInt(TaskDrawer::getPosition).thenComparing(TaskDrawer::getId))
                .map(d -> drawer(d, done)).toList();
    }

    private Map<String, Object> drawer(TaskDrawer d, Set<Long> doneColumns) {
        List<Task> inside = d.getProject().getTasks().stream()
                .filter(t -> t.getDrawer() != null && t.getDrawer().getId().equals(d.getId())).toList();
        return J.obj(
                "id", Ids.enc(Ids.DRAWER, d.getId()),
                "name", d.getName(),
                "position", d.getPosition(),
                "startDate", d.getStartDate(),
                "endDate", d.getEndDate(),
                "taskCount", inside.size(),
                "doneCount", inside.stream().filter(t -> t.getColumn() != null && doneColumns.contains(t.getColumn().getId())).count(),
                "version", d.getVersion(),
                "createdAt", d.getCreatedAt(),
                "updatedAt", d.getUpdatedAt());
    }

    // ---------- tasks ----------

    public Map<String, Object> task(Task t) {
        return tasks(List.of(t), Set.of()).get(0);
    }

    public Map<String, Object> task(Task t, Set<String> expand) {
        return tasks(List.of(t), expand).get(0);
    }

    /** Batch mapping: one query per relation instead of one per task. */
    public List<Map<String, Object>> tasks(List<Task> list, Set<String> expand) {
        if (list.isEmpty()) return List.of();
        List<Long> ids = list.stream().map(Task::getId).toList();
        Map<Long, TaskExt> exts = exts(list);
        Map<Long, List<String>> labels = new HashMap<>();
        for (TaskLabel tl : taskLabels.findByTaskIdIn(ids)) labels.computeIfAbsent(tl.taskId, k -> new ArrayList<>()).add(Ids.enc(Ids.LABEL, tl.labelId));
        Map<Long, Long> commentCounts = counts(comments.countByTasks(ids));
        Map<Long, Long> attachmentCounts = counts(attachments.countByTasks(ids));
        Map<Long, int[]> checks = new HashMap<>();
        for (ChecklistItem i : checklist.findByTaskIdIn(ids)) {
            int[] c = checks.computeIfAbsent(i.taskId, k -> new int[2]);
            c[0]++;
            if (i.done) c[1]++;
        }
        Map<Long, List<String>> blockedBy = new HashMap<>();
        for (TaskDependency d : dependencies.findByTaskIdIn(ids)) blockedBy.computeIfAbsent(d.taskId, k -> new ArrayList<>()).add(Ids.enc(Ids.TASK, d.blockedById));
        Map<Long, Set<Long>> doneByProject = new HashMap<>();

        List<Map<String, Object>> out = new ArrayList<>();
        for (Task t : list) {
            TaskExt e = exts.get(t.getId());
            Set<Long> done = doneByProject.computeIfAbsent(t.getProject().getId(), k -> doneColumnIds(t.getProject()));
            int[] ck = checks.getOrDefault(t.getId(), new int[2]);
            Map<String, Object> m = J.obj(
                    "id", Ids.enc(Ids.TASK, t.getId()),
                    "number", e.number,
                    "projectId", Ids.enc(Ids.PROJECT, t.getProject().getId()),
                    "columnId", t.getColumn() == null ? null : Ids.enc(Ids.COLUMN, t.getColumn().getId()),
                    "drawerId", t.getDrawer() == null ? null : Ids.enc(Ids.DRAWER, t.getDrawer().getId()),
                    "position", e.position,
                    "title", t.getTitle(),
                    "description", t.getDescription(),
                    "priority", t.getPriority() == null ? "MEDIUM" : t.getPriority().name(),
                    "startDate", t.getStartDate(),
                    "endDate", t.getEndDate(),
                    "assigneeIds", t.getAssignee() == null ? List.of() : List.of(Ids.enc(Ids.MEMBER, t.getAssignee().getId())),
                    "authorId", t.getAuthor() == null ? null : Ids.enc(Ids.MEMBER, t.getAuthor().getId()),
                    "labelIds", labels.getOrDefault(t.getId(), List.of()),
                    "estimate", e.estimate,
                    "checklist", J.obj("total", ck[0], "done", ck[1]),
                    "commentCount", commentCounts.getOrDefault(t.getId(), 0L),
                    "attachmentCount", attachmentCounts.getOrDefault(t.getId(), 0L),
                    "blockedBy", blockedBy.getOrDefault(t.getId(), List.of()),
                    "customFields", Objects.requireNonNullElse(readJson(e.customFields), Map.of()),
                    "status", t.getColumn() != null && done.contains(t.getColumn().getId()) ? "DONE" : "OPEN",
                    "completedAt", e.completedAt,
                    "archived", e.archived,
                    "version", t.getVersion() == null ? 0 : t.getVersion(),
                    "createdAt", t.getCreatedAt(),
                    "updatedAt", updatedAt(t, e));
            if (expand.contains("assignee") || expand.contains("assignees")) {
                m.put("assignees", t.getAssignee() == null ? List.of() : List.of(memberSummary(t.getAssignee())));
            }
            if (expand.contains("author")) m.put("author", t.getAuthor() == null ? null : memberSummary(t.getAuthor()));
            if (expand.contains("column") && t.getColumn() != null) {
                m.put("column", J.obj("id", Ids.enc(Ids.COLUMN, t.getColumn().getId()), "name", t.getColumn().getName()));
            }
            out.add(m);
        }
        return out;
    }

    public Map<String, Object> memberSummary(ProjectMember m) {
        return J.obj("id", Ids.enc(Ids.MEMBER, m.getId()), "displayName", m.getDisplayName(),
                "userId", Ids.enc(Ids.USER, m.accountId()), "username", m.isPlaceholder() ? null : m.getName(),
                "placeholder", m.isPlaceholder());
    }

    private static Map<Long, Long> counts(List<Object[]> rows) {
        Map<Long, Long> out = new HashMap<>();
        for (Object[] r : rows) out.put((Long) r[0], (Long) r[1]);
        return out;
    }

    public Map<String, Object> label(Label l) {
        return J.obj("id", Ids.enc(Ids.LABEL, l.id), "name", l.name, "color", l.color);
    }

    public Map<String, Object> checklistItem(ChecklistItem i) {
        return J.obj("id", Ids.enc(Ids.CHECKLIST, i.id), "text", i.text, "done", i.done, "position", i.position,
                "assigneeId", Ids.enc(Ids.MEMBER, i.assigneeMemberId));
    }

    public Map<String, Object> comment(Comment c, List<CommentReaction> reactions) {
        Map<String, List<String>> r = new TreeMap<>();
        for (CommentReaction cr : reactions) {
            if (cr.commentId.equals(c.id)) r.computeIfAbsent(cr.emoji, k -> new ArrayList<>()).add(Ids.enc(Ids.MEMBER, cr.memberId));
        }
        return J.obj(
                "id", Ids.enc(Ids.COMMENT, c.id),
                "taskId", Ids.enc(Ids.TASK, c.taskId),
                "authorId", Ids.enc(Ids.MEMBER, c.authorMemberId),
                "body", c.body,
                "mentions", J.csv(c.mentions).stream().map(s -> Ids.enc(Ids.MEMBER, Long.parseLong(s))).toList(),
                "parentId", Ids.enc(Ids.COMMENT, c.parentId),
                "reactions", r,
                "editedAt", c.editedAt,
                "createdAt", c.createdAt,
                "updatedAt", c.updatedAt);
    }

    // ---------- events ----------

    public Map<String, Object> event(Event ev) {
        EventExt e = ext(ev);
        List<String> att = attendees.findByEventIdIn(List.of(ev.getId())).stream().map(a -> Ids.enc(Ids.MEMBER, a.memberId)).toList();
        List<String> linked = eventTasks.findByEventIdIn(List.of(ev.getId())).stream().map(l -> Ids.enc(Ids.TASK, l.taskId)).toList();
        return J.obj(
                "id", Ids.enc(Ids.EVENT, ev.getId()),
                "projectId", Ids.enc(Ids.PROJECT, ev.getProject().getId()),
                "type", ev.getType() == null ? "MEETING" : ev.getType().name().toUpperCase(),
                "title", e.title != null ? e.title : ev.getText(),
                "description", e.description,
                "startsAt", utc(ev.getDate()),
                "endsAt", e.endsAt,
                "allDay", e.allDay,
                "location", e.location,
                "recurrence", e.recurrence,
                "exceptionDates", J.csv(e.exdates),
                "attendeeIds", att,
                "authorId", ev.getAuthor() == null ? null : Ids.enc(Ids.MEMBER, ev.getAuthor().getId()),
                "linkedTaskIds", linked,
                "version", e.revision,
                "createdAt", ev.getCreatedAt(),
                "updatedAt", updatedAt(ev, e.createdAt, e.updatedAt));
    }

    public Map<String, Object> rsvps(Event ev) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (EventAttendee a : attendees.findByEventId(ev.getId())) out.put(Ids.enc(Ids.MEMBER, a.memberId), a.response);
        return out;
    }

    // ---------- blackboard ----------

    public Map<String, Object> blackboard(Blackboard b) {
        return J.obj(
                "id", Ids.enc(Ids.BLACKBOARD, b.getId()),
                "projectId", Ids.enc(Ids.PROJECT, b.getProject().getId()),
                "name", b.getName(),
                "main", b.getId().equals(b.getProject().getMainBlackboard().getId()),
                "bounds", J.obj("minRow", b.getMinRow(), "maxRow", b.getMaxRow(), "minCol", b.getMinCol(), "maxCol", b.getMaxCol()),
                "elementCount", b.getElements().size(),
                "childBlackboardIds", b.getElements().stream().map(BlackboardElement::getLinkedBlackboard).filter(Objects::nonNull)
                        .map(Blackboard::getId).distinct().sorted().map(id -> Ids.enc(Ids.BLACKBOARD, id)).toList(),
                "createdById", Ids.enc(Ids.USER, b.getCreatedByUserId()),
                "version", b.getRevision());
    }

    /** Simplified placed elements, for drawing a miniature. Nested boards are ids, never expanded. */
    public Map<String, Object> blackboardPreview(Blackboard b) {
        return J.obj(
                "id", Ids.enc(Ids.BLACKBOARD, b.getId()),
                "name", b.getName(),
                "bounds", blackboard(b).get("bounds"),
                "elements", b.getElements().stream().filter(e -> e.getRow() != null && e.getCol() != null).map(e -> {
                    String text = e.getTextContent();
                    return J.obj(
                            "id", Ids.enc(Ids.ELEMENT, e.getId()),
                            "attachmentType", e.getAttachmentType() == null ? "NONE" : e.getAttachmentType().name(),
                            "row", e.getRow(), "col", e.getCol(), "width", e.getWidth(), "height", e.getHeight(),
                            "text", text != null && text.length() > 120 ? text.substring(0, 120) : text,
                            "thumbnailUrl", e.getImageUrl() != null ? e.getImageUrl() : e.getPdfThumbnailUrl(),
                            "blackboardId", e.getLinkedBlackboard() == null ? null : Ids.enc(Ids.BLACKBOARD, e.getLinkedBlackboard().getId()));
                }).toList());
    }

    public static final String REF_PREFIX = "ref:";

    public Map<String, Object> element(BlackboardElement el) {
        String type = el.getAttachmentType() == null ? "NONE" : el.getAttachmentType().name();
        Map<String, Object> link = null;
        Map<String, Object> reference = null;
        String raw = el.getLinkUrl();
        if (raw != null && raw.startsWith(REF_PREFIX)) {
            // References are stored as "ref:TASK:42" in the link column.
            String[] parts = raw.split(":");
            if (parts.length == 3) {
                boolean task = parts[1].equals("TASK");
                reference = J.obj("type", parts[1], "id", Ids.enc(task ? Ids.TASK : Ids.EVENT, Long.parseLong(parts[2])));
            }
        } else if (raw != null) {
            link = J.obj("url", raw);
        }
        if (el.getLinkedBlackboard() != null) {
            reference = J.obj("type", "BLACKBOARD", "id", Ids.enc(Ids.BLACKBOARD, el.getLinkedBlackboard().getId()));
        }
        return J.obj(
                "id", Ids.enc(Ids.ELEMENT, el.getId()),
                "blackboardId", Ids.enc(Ids.BLACKBOARD, el.getBlackboard().getId()),
                "type", el.getAttachmentType() == AttachmentType.IMAGE ? "IMAGE" : "TEXT",
                "attachmentType", type,
                "row", el.getRow(),
                "col", el.getCol(),
                "width", el.getWidth(),
                "height", el.getHeight(),
                "text", el.getTextContent(),
                "imageUrl", el.getImageUrl(),
                "pdf", el.getPdfUrl() == null ? null : J.obj("url", el.getPdfUrl(), "thumbnailUrl", el.getPdfThumbnailUrl(), "fileName", el.getPdfFileName()),
                "link", link,
                "reference", reference,
                "staged", el.getRow() == null,
                "shelfPosition", el.getRow() == null ? el.getShelfPosition() : null,
                "creatorId", el.getCreator() == null ? null : Ids.enc(Ids.MEMBER, el.getCreator().getId()),
                "version", el.getVersion() == null ? 0 : el.getVersion(),
                "createdAt", el.getCreatedAt());
    }

    // ---------- misc ----------

    public Map<String, Object> notification(UserNotification n) {
        return J.obj(
                "id", Ids.enc(Ids.NOTIFICATION, n.id),
                "kind", n.kind,
                "title", n.title,
                "body", n.body,
                "projectId", Ids.enc(Ids.PROJECT, n.projectId),
                "subject", n.subjectType == null ? null : J.obj("type", n.subjectType, "id", n.subjectId),
                "read", n.isRead,
                "createdAt", n.createdAt);
    }

    public Map<String, Object> job(Job j) {
        return J.obj(
                "id", Ids.enc(Ids.JOB, j.id),
                "kind", j.kind,
                "status", j.status,
                "progress", j.progress,
                "result", readJson(j.result),
                "error", readJson(j.error),
                "createdAt", j.createdAt,
                "finishedAt", j.finishedAt);
    }

    public ProjectMember memberOf(Project p, User u) {
        return members.findByProjectIdAndUserId(p.getId(), u.getId()).orElse(null);
    }

    public Task taskRef(Long id) {
        return tasks.findById(id).orElse(null);
    }
}
