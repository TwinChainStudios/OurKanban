package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.api.transfer.*;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/v1")
@Transactional
public class ProjectsController {

    private final Access access;
    private final Views views;
    private final ProjectRepository projects;
    private final WorkGroupRepository groups;
    private final DashboardColumnRepository columns;
    private final EventRepository events;
    private final LabelRepo labels;
    private final TemplateRepo templates;
    private final ProjectOps ops;
    private final RoleOps roles;
    private final CustomFields customFields;
    private final ActivityService activity;
    private final JobService jobs;
    private final ProjectTransfer transfer;

    public ProjectsController(Access access, Views views, ProjectRepository projects, WorkGroupRepository groups,
                              DashboardColumnRepository columns, EventRepository events, LabelRepo labels,
                              TemplateRepo templates, ProjectOps ops, RoleOps roles, CustomFields customFields,
                              ActivityService activity, JobService jobs, ProjectTransfer transfer) {
        this.access = access;
        this.views = views;
        this.projects = projects;
        this.groups = groups;
        this.columns = columns;
        this.events = events;
        this.labels = labels;
        this.templates = templates;
        this.ops = ops;
        this.roles = roles;
        this.customFields = customFields;
        this.activity = activity;
        this.jobs = jobs;
        this.transfer = transfer;
    }

    private static String pid(Project p) { return Ids.enc(Ids.PROJECT, p.getId()); }

    private void log(String event, Project p, Diff d, Map<String, Object> data) {
        activity.event(event).project(p.getWorkGroup().getId(), p.getId()).subject("PROJECT", pid(p), p.getName()).changes(d).data(data).save();
    }

    private Map<String, Object> view(Project p, Set<String> expand) {
        Map<String, Object> m = views.project(p);
        if (expand.contains("columns")) {
            Set<Long> done = views.doneColumnIds(p);
            m.put("columns", columns.findByProjectIdOrderByPositionAscIdAsc(p.getId()).stream().map(c -> views.column(c, done)).toList());
        }
        if (expand.contains("members")) m.put("members", p.getMembers().stream().map(views::member).toList());
        if (expand.contains("labels")) m.put("labels", labels.findByProjectIdOrderByName(p.getId()).stream().map(views::label).toList());
        if (expand.contains("roles")) m.put("roles", roles.list(p).stream().map(views::role).toList());
        return m;
    }

    @GetMapping("/projects")
    @RequireScope("projects:read")
    public Map<String, Object> list(HttpServletRequest req) {
        ListQuery q = ListQuery.of(req);
        Long groupId = q.param("workGroupId") == null ? null : Ids.dec(Ids.WORKGROUP, q.param("workGroupId"));
        boolean archived = Boolean.TRUE.equals(q.bool("archived"));
        String term = q.param("q") == null ? null : q.param("q").toLowerCase();
        List<Project> list = groups.findByUsers_Id(access.ctx().userId).stream()
                .filter(g -> groupId == null || g.getId().equals(groupId))
                .flatMap(g -> g.getProjects().stream())
                .filter(access::canSee)
                .filter(p -> views.ext(p).archived == archived)
                .filter(p -> term == null || p.getName().toLowerCase().contains(term))
                .sorted(Comparator.comparing(Project::getId)).toList();
        return q.page(list, Map.of("name", ListQuery.by(Project::getName), "createdAt", ListQuery.by(Project::getId),
                "updatedAt", ListQuery.by(p -> Views.updatedAt(p, views.ext(p).createdAt, views.ext(p).updatedAt))), p -> view(p, q.expand));
    }

    @PostMapping("/workgroups/{workGroupId}/projects")
    @RequireScope("projects:write")
    @SuppressWarnings("unchecked")
    public ResponseEntity<Object> create(@PathVariable String workGroupId, @RequestBody(required = false) JsonNode body) {
        WorkGroup g = access.leaderGroup(workGroupId);
        Patch b = new Patch(body);
        String name = b.requireStr("name");
        if (name.length() > 255) throw ApiException.invalid("name", "too_long", "must be at most 255 characters");
        Map<String, Object> structure = null;
        if (b.str("templateId") != null) structure = new LinkedHashMap<>(ops.template(b.str("templateId")));
        List<String> cols = b.strList("columns");
        if (cols != null) {
            if (cols.isEmpty()) throw ApiException.invalid("columns", "empty", "must contain at least one column");
            if (structure == null) structure = new LinkedHashMap<>();
            List<Object> c = new ArrayList<>();
            for (int i = 0; i < cols.size(); i++) c.add(J.obj("name", cols.get(i), "isDone", i == cols.size() - 1 ? Boolean.TRUE : null));
            structure.put("columns", c);
        }
        List<Long> memberUsers = b.ids("memberUserIds", Ids.USER);
        if (memberUsers != null) {
            for (Long u : memberUsers) if (!g.hasMember(u)) throw ApiException.invalid("memberUserIds", "not_member", "must be members of the working group");
        }
        String color = color(b, "color");
        Project p = ops.create(g, name, b.str("description", 10000), color, structure);
        return ResponseEntity.status(201).body(views.project(p));
    }

    private static String color(Patch b, String f) {
        String c = b.str(f);
        if (c != null && !c.matches("#[0-9a-fA-F]{6}")) throw ApiException.invalid(f, "format", "must be a hex colour like #6366f1");
        return c;
    }

    @GetMapping("/projects/{projectId}")
    @RequireScope("projects:read")
    public Map<String, Object> get(@PathVariable String projectId, HttpServletRequest req) {
        return view(access.project(projectId, "PROJECT_VIEW"), ListQuery.of(req).expand);
    }

    @PatchMapping("/projects/{projectId}")
    @RequireScope("projects:write")
    @SuppressWarnings("unchecked")
    public Map<String, Object> update(@PathVariable String projectId, @RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Project p = access.project(projectId, null);
        ProjectExt e = views.ext(p);
        Concurrency.check(req, e.revision, () -> views.project(p));
        Patch b = new Patch(body);
        if (!b.has("archived")) access.requireNotArchived(p);
        Diff d = new Diff();
        if (b.has("name")) {
            if (!p.getWorkGroup().isLeader(access.ctx().userId)) throw ApiException.forbidden("Only the working group leader can rename projects");
            String name = b.requireStr("name");
            if (p.getWorkGroup().getProjects().stream().anyMatch(x -> !x.getId().equals(p.getId()) && x.getName().equalsIgnoreCase(name))) {
                throw ApiException.invalid("name", "duplicate", "a project with that name already exists in this working group");
            }
            d.put("name", p.getName(), name);
            p.setName(name);
        }
        if (b.has("description") || b.has("color") || b.has("settings")) access.require(p, "PROJECT_EDIT");
        if (b.has("description")) { String v = b.str("description", 10000); d.put("description", e.description, v); e.description = v; }
        if (b.has("color")) { String v = color(b, "color"); d.put("color", e.color, v); e.color = v; }
        if (b.has("settings")) {
            Patch s = b.obj("settings");
            Map<String, Object> current = views.readJson(e.settings) instanceof Map<?, ?> m ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
            if (s == null) {
                current.clear();
            } else {
                if (s.has("defaultColumnId")) {
                    Long colId = s.id("defaultColumnId", Ids.COLUMN);
                    if (colId != null && columns.findById(colId).filter(c -> c.getProject().getId().equals(p.getId())).isEmpty()) {
                        throw ApiException.invalid("settings.defaultColumnId", "not_found", "must be a column of this project");
                    }
                    current.put("defaultColumnId", colId == null ? null : Ids.enc(Ids.COLUMN, colId));
                }
                for (String k : List.of("wipLimitsEnabled", "allowGuestComments")) if (s.has(k)) current.put(k, Boolean.TRUE.equals(s.bool(k)));
                if (s.has("estimateUnit")) current.put("estimateUnit", s.oneOf("estimateUnit", "POINTS", "HOURS"));
            }
            d.put("settings", views.readJson(e.settings), current);
            e.settings = views.writeJson(current);
        }
        if (b.has("archived")) {
            access.require(p, "PROJECT_DELETE");
            boolean v = Boolean.TRUE.equals(b.bool("archived"));
            d.put("archived", e.archived, v);
            e.archived = v;
        }
        e.revision++;
        e.updatedAt = Instant.now();
        log("project.updated", p, d, null);
        return views.project(p);
    }

    @DeleteMapping("/projects/{projectId}")
    @RequireScope("admin")
    public ResponseEntity<Object> delete(@PathVariable String projectId, @RequestParam(defaultValue = "false") boolean dryRun, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_DELETE");
        Concurrency.check(req, views.ext(p).revision, () -> views.project(p));
        Map<String, Object> impact = J.obj("tasks", p.getTasks().size(), "events", p.getEvents().size(), "columns", p.getColumns().size(), "members", p.getMembers().size());
        log("project.deleted", p, null, impact);
        Long id = p.getId();
        if (!dryRun) {
            views.flushAndClear();
            Project fresh = projects.findById(id).orElseThrow();
            fresh.getWorkGroup().getProjects().remove(fresh);
            projects.delete(fresh);
            projects.flush();
        }
        return DryRun.finish(dryRun, 204, dryRun ? J.obj("wouldDelete", impact) : null);
    }

    @PostMapping("/projects/{projectId}/archive")
    @RequireScope("projects:write")
    public Map<String, Object> archive(@PathVariable String projectId) {
        Project p = access.project(projectId, "PROJECT_DELETE");
        ProjectExt e = views.ext(p);
        if (!e.archived) {
            e.archived = true;
            e.revision++;
            e.updatedAt = Instant.now();
            log("project.archived", p, null, null);
        }
        return views.project(p);
    }

    @PostMapping("/projects/{projectId}/unarchive")
    @RequireScope("projects:write")
    public Map<String, Object> unarchive(@PathVariable String projectId) {
        Project p = access.project(projectId, "PROJECT_DELETE");
        ProjectExt e = views.ext(p);
        if (e.archived) {
            e.archived = false;
            e.revision++;
            e.updatedAt = Instant.now();
            log("project.unarchived", p, null, null);
        }
        return views.project(p);
    }

    @PostMapping("/projects/{projectId}/duplicate")
    @RequireScope("projects:write")
    public ResponseEntity<Object> duplicate(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Patch b = new Patch(body);
        String name = b.requireStr("name");
        WorkGroup target = b.str("workGroupId") != null ? access.leaderGroup(b.str("workGroupId")) : p.getWorkGroup();
        if (!target.isLeader(access.ctx().userId)) throw ApiException.forbidden("Only the target working group's leader can create projects");
        Set<String> include = new HashSet<>(Optional.ofNullable(b.strList("include")).orElse(List.of("tasks", "events", "blackboard", "labels", "themes")));
        for (String i : include) {
            if (!Set.of("tasks", "events", "blackboard", "members", "labels", "themes").contains(i)) throw ApiException.invalid("include", "enum", "contains an unknown section: " + i);
        }
        Long sourceId = p.getId();
        Long targetId = target.getId();
        Job job = jobs.start("DUPLICATE", (progress, j) -> {
            Project src = access.projectById(sourceId, "PROJECT_VIEW");
            Project copy = transfer.duplicate(src, groups.findById(targetId).orElseThrow(), name, include);
            activity.event("project.duplicated").project(src.getWorkGroup().getId(), sourceId).subject("PROJECT", pid(src), src.getName())
                    .data(J.obj("copyId", pid(copy))).save();
            return J.obj("projectId", pid(copy));
        });
        return ResponseEntity.status(202).body(views.job(job));
    }

    @PostMapping("/projects/{projectId}/move")
    @RequireScope("admin")
    public Map<String, Object> move(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.project(projectId, "PROJECT_DELETE");
        Patch b = new Patch(body);
        String gid = b.str("workGroupId");
        if (gid == null) throw ApiException.invalid("workGroupId", "required", "is required");
        WorkGroup from = p.getWorkGroup();
        WorkGroup to = access.leaderGroup(gid);
        if (!from.isLeader(access.ctx().userId)) throw ApiException.forbidden("Only the leader of the current working group can move the project");
        if (to.getId().equals(from.getId())) return views.project(p);
        if (to.getProjects().stream().anyMatch(x -> x.getName().equalsIgnoreCase(p.getName()))) throw ApiException.conflict("The target group already has a project with this name");
        from.getProjects().remove(p);
        p.setWorkGroup(to);
        to.getProjects().add(p);
        projects.saveAndFlush(p);
        log("project.moved", p, new Diff().put("workGroupId", Ids.enc(Ids.WORKGROUP, from.getId()), Ids.enc(Ids.WORKGROUP, to.getId())), null);
        return views.project(p);
    }

    @GetMapping("/projects/{projectId}/snapshot")
    @RequireScope("projects:read")
    public Map<String, Object> snapshot(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ListQuery q = ListQuery.of(req);
        boolean full = "full".equalsIgnoreCase(q.param("detail"));
        boolean includeDone = Boolean.TRUE.equals(q.bool("includeDone"));
        Set<Long> done = views.doneColumnIds(p);
        Map<String, String> labelNames = labels.findByProjectIdOrderByName(p.getId()).stream()
                .collect(Collectors.toMap(l -> Ids.enc(Ids.LABEL, l.id), l -> l.name));
        List<Object> cols = new ArrayList<>();
        for (DashboardColumn c : columns.findByProjectIdOrderByPositionAscIdAsc(p.getId())) {
            boolean isDone = done.contains(c.getId());
            List<Task> ts = c.getTasks();
            List<Map<String, Object>> mapped = views.tasks(ts, Set.of());
            List<Map<String, Object>> rows = new ArrayList<>();
            for (int i = 0; i < ts.size(); i++) {
                Map<String, Object> t = mapped.get(i);
                if (Boolean.TRUE.equals(t.get("archived"))) continue;
                Task task = ts.get(i);
                Map<String, Object> row = J.obj("id", t.get("id"), "number", t.get("number"), "title", t.get("title"),
                        "priority", t.get("priority"), "assignee", task.getAssignee() == null ? null : task.getAssignee().getDisplayName(),
                        "endDate", t.get("endDate"), "labels", ((List<String>) t.get("labelIds")).stream().map(labelNames::get).toList(),
                        "position", t.get("position"));
                if (t.get("drawerId") != null) row.put("drawerId", t.get("drawerId"));
                if (!((List<?>) t.get("blockedBy")).isEmpty()) row.put("blockedBy", t.get("blockedBy"));
                if (full) {
                    row.put("description", t.get("description"));
                    row.put("checklist", t.get("checklist"));
                    row.put("customFields", t.get("customFields"));
                }
                rows.add(row);
            }
            rows.sort(Comparator.comparing(r -> (Double) r.get("position"), Comparator.nullsLast(Comparator.naturalOrder())));
            rows.forEach(r -> r.remove("position"));
            Map<String, Object> col = J.obj("id", Ids.enc(Ids.COLUMN, c.getId()), "name", c.getName(), "isDone", isDone, "taskCount", rows.size());
            if (!isDone || includeDone) col.put("tasks", rows);
            cols.add(col);
        }
        Instant now = Instant.now();
        List<Object> upcoming = events.findByProjectId(p.getId()).stream()
                .flatMap(e -> {
                    EventExt x = views.ext(e);
                    return Recurrence.occurrences(Views.utc(e.getDate()), x.recurrence, J.csvSet(x.exdates), now, now.plus(14, ChronoUnit.DAYS)).stream()
                            .map(at -> J.obj("id", Ids.enc(Ids.EVENT, e.getId()), "title", x.title != null ? x.title : e.getText(), "startsAt", at));
                })
                .sorted(Comparator.comparing(m -> (Instant) m.get("startsAt"))).map(m -> (Object) m).toList();
        return J.obj(
                "project", J.obj("id", pid(p), "name", p.getName(), "description", views.ext(p).description, "archived", views.ext(p).archived),
                "columns", cols,
                "drawers", views.drawers(p),
                "members", p.getMembers().stream().map(m -> J.obj("id", Ids.enc(Ids.MEMBER, m.getId()), "displayName", m.getDisplayName(),
                        "placeholder", m.isPlaceholder(), "roles", m.getRoles().stream().map(Role::getName).sorted().toList())).toList(),
                "labels", labels.findByProjectIdOrderByName(p.getId()).stream().map(views::label).toList(),
                "upcomingEvents", upcoming,
                "you", J.obj("memberId", Ids.enc(Ids.MEMBER, access.member(p).getId()), "permissions", access.permissions(p, access.ctx().userId).stream().sorted().toList()));
    }

    @GetMapping("/projects/{projectId}/stats")
    @RequireScope("projects:read")
    public Map<String, Object> stats(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ListQuery q = ListQuery.of(req);
        LocalDate to = q.param("to") == null ? LocalDate.now(ZoneOffset.UTC) : LocalDate.parse(q.param("to"));
        LocalDate from = q.param("from") == null ? to.minusDays(30) : LocalDate.parse(q.param("from"));
        String groupBy = Optional.ofNullable(q.param("groupBy")).orElse("week").toLowerCase();
        if (!Set.of("day", "week", "assignee", "label").contains(groupBy)) throw ApiException.badRequest("groupBy must be day, week, assignee or label");
        Set<Long> done = views.doneColumnIds(p);
        Map<Long, TaskExt> exts = views.exts(p.getTasks());
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        int open = 0, overdue = 0, completedInRange = 0, createdInRange = 0;
        List<Long> cycleHours = new ArrayList<>();
        Map<String, int[]> groups = new TreeMap<>();
        Map<String, Integer> workload = new TreeMap<>();
        Map<String, Integer> byPriority = new TreeMap<>();
        for (Task t : p.getTasks()) {
            TaskExt e = exts.get(t.getId());
            boolean isDone = t.getColumn() != null && done.contains(t.getColumn().getId());
            byPriority.merge(t.getPriority() == null ? "MEDIUM" : t.getPriority().name(), 1, Integer::sum);
            if (!isDone) {
                open++;
                if (t.getEndDate() != null && t.getEndDate().isBefore(today)) overdue++;
                workload.merge(t.getAssignee() == null ? "unassigned" : t.getAssignee().getDisplayName(), 1, Integer::sum);
            }
            LocalDate created = t.getCreatedAt() == null ? null : t.getCreatedAt().atZone(ZoneOffset.UTC).toLocalDate();
            if (created != null && !created.isBefore(from) && !created.isAfter(to)) createdInRange++;
            if (isDone && e.completedAt != null) {
                LocalDate completed = e.completedAt.atZone(ZoneOffset.UTC).toLocalDate();
                if (!completed.isBefore(from) && !completed.isAfter(to)) {
                    completedInRange++;
                    if (t.getCreatedAt() != null) cycleHours.add(Duration.between(t.getCreatedAt(), e.completedAt).toHours());
                    String key = switch (groupBy) {
                        case "day" -> completed.toString();
                        case "week" -> completed.get(IsoFields.WEEK_BASED_YEAR) + "-W" + String.format("%02d", completed.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
                        case "assignee" -> t.getAssignee() == null ? "unassigned" : t.getAssignee().getDisplayName();
                        default -> "all";
                    };
                    groups.computeIfAbsent(key, k -> new int[1])[0]++;
                }
            }
        }
        Collections.sort(cycleHours);
        Double median = cycleHours.isEmpty() ? null : cycleHours.get(cycleHours.size() / 2) / 24.0;
        List<Object> throughput = groups.entrySet().stream().map(en -> (Object) J.obj("key", en.getKey(), "completed", en.getValue()[0])).toList();
        return J.obj("from", from, "to", to, "groupBy", groupBy,
                "openTasks", open, "overdueTasks", overdue, "createdInRange", createdInRange, "completedInRange", completedInRange,
                "medianCycleTimeDays", median, "throughput", throughput, "workload", workload, "byPriority", byPriority);
    }

    @PostMapping("/projects/{projectId}/exports")
    @RequireScope("projects:read")
    public ResponseEntity<Object> export(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Patch b = new Patch(body);
        String format = b.oneOf("format", "JSON", "CSV", "ICS");
        if (format == null) throw ApiException.invalid("format", "required", "is required (JSON, CSV or ICS)");
        Set<String> include = new HashSet<>(Optional.ofNullable(b.strList("include")).orElse(List.of()));
        ProjectTransfer.checkSections(include);
        if (include.contains("activity")) access.require(p, "ACTIVITY_VIEW");
        Long id = p.getId();
        Job job = jobs.start("EXPORT", (progress, j) -> {
            return transfer.export(access.projectById(id, "PROJECT_VIEW"), format, include);
        });
        return ResponseEntity.status(202).body(views.job(job));
    }

    @PostMapping("/workgroups/{workGroupId}/imports")
    @RequireScope("projects:write")
    public ResponseEntity<Object> importProject(@PathVariable String workGroupId, @RequestBody(required = false) JsonNode body,
                                                @RequestParam(defaultValue = "false") boolean dryRun) {
        WorkGroup g = access.leaderGroup(workGroupId);
        Patch b = new Patch(body);
        String fileId = b.str("fileId");
        if (fileId == null) throw ApiException.invalid("fileId", "required", "is required");
        String source = b.oneOf("source", "OURKANBAN", "CSV", "TRELLO", "JIRA");
        if (source == null) throw ApiException.invalid("source", "required", "is required");
        ProjectTransfer.Request request = transfer.request(g, fileId, source, map(b, "mapping"), b.str("name", 200), map(b, "people"));
        Map<String, Object> preview = transfer.preview(g, request); // refuses a bad file now rather than in the job
        if (dryRun) return DryRun.finish(true, 200, preview);
        Long groupId = g.getId();
        Job job = jobs.start("IMPORT", (progress, j) -> {
            ProjectImporter.Result r = transfer.run(groups.findById(groupId).orElseThrow(), request);
            return J.obj("projectId", pid(r.project()), "created", r.created(), "warnings", r.warnings());
        });
        return ResponseEntity.status(202).body(views.job(job));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Patch b, String field) {
        if (!b.has(field) || b.isNull(field)) return Map.of();
        if (!(views.readJson(b.json(field)) instanceof Map<?, ?> m)) throw ApiException.invalid(field, "type", "must be an object");
        return (Map<String, Object>) m;
    }

    @GetMapping("/templates")
    @RequireScope("projects:read")
    public Map<String, Object> templates(HttpServletRequest req) {
        return ListQuery.of(req).page(ops.listTemplates(), Map.of("name", ListQuery.by(t -> (String) t.get("name"))), t -> t);
    }

    @PostMapping("/projects/{projectId}/save-as-template")
    @RequireScope("projects:write")
    public ResponseEntity<Object> saveAsTemplate(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.project(projectId, "PROJECT_EDIT");
        Patch b = new Patch(body);
        ProjectTemplate t = new ProjectTemplate();
        t.ownerUserId = access.ctx().userId;
        t.name = b.requireStr("name");
        t.description = b.str("description", 2000);
        t.structure = views.writeJson(ops.structure(p));
        templates.save(t);
        log("project.template_saved", p, null, J.obj("templateId", Ids.enc(Ids.TEMPLATE, t.id)));
        return ResponseEntity.status(201).body(J.obj("id", Ids.enc(Ids.TEMPLATE, t.id), "name", t.name, "description", t.description,
                "builtIn", false, "structure", views.readJson(t.structure), "createdAt", t.createdAt));
    }

    @GetMapping("/projects/{projectId}/custom-fields")
    @RequireScope("projects:read")
    public Map<String, Object> getCustomFields(@PathVariable String projectId) {
        return ListQuery.all(customFields.definitions(access.project(projectId, "PROJECT_VIEW")));
    }

    @PutMapping("/projects/{projectId}/custom-fields")
    @RequireScope("projects:write")
    public Map<String, Object> putCustomFields(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "PROJECT_EDIT");
        Patch b = new Patch(body);
        List<Patch> defs = b.has("fields") ? b.objList("fields") : List.of();
        List<Map<String, Object>> parsed = customFields.parseDefinitions(defs);
        views.ext(p).customFields = views.writeJson(parsed);
        log("project.custom_fields_updated", p, null, J.obj("fields", parsed.size()));
        return ListQuery.all(parsed);
    }
}
