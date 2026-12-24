package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.dto.domain.projects.CreateProjectRequest;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.*;
import com.twinchainstudios.ourkanban.service.domain.ProjectService;
import com.twinchainstudios.ourkanban.service.domain.TaskDrawerService;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Project-level operations: creation from structures/templates, export, import and duplication. */
@Service
public class ProjectOps {

    public static final Map<String, Map<String, Object>> BUILT_IN_TEMPLATES = new LinkedHashMap<>();

    static {
        BUILT_IN_TEMPLATES.put("tpl_basic", J.obj("name", "Basic kanban", "description", "To do, doing, done.",
                "columns", List.of(col("To do", null), col("Doing", null), col("Done", true))));
        BUILT_IN_TEMPLATES.put("tpl_scrum", J.obj("name", "Scrum sprint", "description", "Backlog to done with review, plus story points.",
                "columns", List.of(col("Backlog", null), col("Sprint", null), col("In progress", null), col("Review", null), col("Done", true)),
                "labels", List.of(J.obj("name", "feature", "color", "#3b82f6"), J.obj("name", "bug", "color", "#ef4444"), J.obj("name", "chore", "color", "#a3a3a3")),
                "settings", J.obj("estimateUnit", "POINTS")));
        BUILT_IN_TEMPLATES.put("tpl_bugs", J.obj("name", "Bug tracking", "description", "Triage, fix and verify bugs.",
                "columns", List.of(col("Reported", null), col("Triaged", null), col("Fixing", null), col("Verifying", null), col("Closed", true)),
                "labels", List.of(J.obj("name", "critical", "color", "#dc2626"), J.obj("name", "regression", "color", "#f97316"), J.obj("name", "ui", "color", "#8b5cf6"))));
    }

    private static Map<String, Object> col(String name, Boolean done) {
        return J.obj("name", name, "isDone", done);
    }

    private final ProjectService projectService;
    private final ProjectRepository projects;
    private final WorkGroupRepository groups;
    private final DashboardColumnRepository columns;
    private final TaskDrawerService drawers;
    private final LabelRepo labels;
    private final TemplateRepo templates;
    private final ChecklistRepo checklist;
    private final CommentRepo comments;
    private final TaskLabelRepo taskLabels;
    private final EventRepository eventRepo;
    private final BlackboardOps blackboards;
    private final BlackboardElementRepository elements;
    private final StoredFileRepo files;
    private final ActivityRepo activityRepo;
    private final Views views;
    private final Access access;
    private final RoleOps roles;
    private final TaskOps taskOps;
    private final EventOps eventOps;
    private final CustomFields customFields;
    private final FileStore fileStore;
    private final ActivityService activity;

    public ProjectOps(ProjectService projectService, ProjectRepository projects, WorkGroupRepository groups,
                      DashboardColumnRepository columns, TaskDrawerService drawers, LabelRepo labels, TemplateRepo templates, ChecklistRepo checklist,
                      CommentRepo comments, TaskLabelRepo taskLabels, EventRepository eventRepo, BlackboardOps blackboards,
                      BlackboardElementRepository elements, StoredFileRepo files, ActivityRepo activityRepo, Views views,
                      Access access, RoleOps roles, TaskOps taskOps, EventOps eventOps, CustomFields customFields,
                      FileStore fileStore, ActivityService activity) {
        this.projectService = projectService;
        this.projects = projects;
        this.groups = groups;
        this.columns = columns;
        this.drawers = drawers;
        this.labels = labels;
        this.templates = templates;
        this.checklist = checklist;
        this.comments = comments;
        this.taskLabels = taskLabels;
        this.eventRepo = eventRepo;
        this.blackboards = blackboards;
        this.elements = elements;
        this.files = files;
        this.activityRepo = activityRepo;
        this.views = views;
        this.access = access;
        this.roles = roles;
        this.taskOps = taskOps;
        this.eventOps = eventOps;
        this.customFields = customFields;
        this.fileStore = fileStore;
        this.activity = activity;
    }

    // ---------- templates ----------

    public List<Map<String, Object>> listTemplates() {
        List<Map<String, Object>> out = new ArrayList<>();
        BUILT_IN_TEMPLATES.forEach((id, t) -> out.add(J.obj("id", id, "name", t.get("name"), "description", t.get("description"),
                "builtIn", true, "structure", t)));
        for (ProjectTemplate t : templates.findByOwnerUserIdOrderByIdDesc(access.ctx().userId)) {
            out.add(J.obj("id", Ids.enc(Ids.TEMPLATE, t.id), "name", t.name, "description", t.description,
                    "builtIn", false, "structure", views.readJson(t.structure), "createdAt", t.createdAt));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> template(String id) {
        if (BUILT_IN_TEMPLATES.containsKey(id)) return BUILT_IN_TEMPLATES.get(id);
        Long tid = Ids.tryDec(Ids.TEMPLATE, id);
        ProjectTemplate t = tid == null ? null : templates.findById(tid).filter(x -> x.ownerUserId.equals(access.ctx().userId)).orElse(null);
        if (t == null) throw ApiException.invalid("templateId", "not_found", "is not a template you can use");
        return (Map<String, Object>) views.readJson(t.structure);
    }

    /** Columns, labels, roles, custom fields and settings of a project, reusable as a template. */
    public Map<String, Object> structure(Project p) {
        Set<Long> done = views.doneColumnIds(p);
        List<Object> cols = columns.findByProjectIdOrderByPositionAscIdAsc(p.getId()).stream().map(c -> {
            ColumnExt e = views.ext(c);
            return (Object) J.obj("name", c.getName(), "color", e.color, "wipLimit", e.wipLimit, "isDone", done.contains(c.getId()));
        }).toList();
        List<Object> lbls = labels.findByProjectIdOrderByName(p.getId()).stream().map(l -> (Object) J.obj("name", l.name, "color", l.color)).toList();
        List<Object> rls = roles.list(p).stream().filter(r -> !Perms.SYSTEM_ROLES.containsKey(r.getName()))
                .map(r -> (Object) J.obj("name", r.getName(), "permissions", r.getPermissions().stream().map(Permission::getCode).sorted().toList())).toList();
        return J.obj("columns", cols, "labels", lbls, "roles", rls, "customFields", customFields.definitions(p),
                "settings", views.readJson(views.ext(p).settings));
    }

    // ---------- creation ----------

    public Project create(WorkGroup g, String name, String description, String color, Map<String, Object> structure) {
        if (access.ctx().keyProjectIds != null) throw ApiException.forbidden("This API key is restricted to existing projects");
        if (projects.findAll().stream().anyMatch(x -> x.getWorkGroup().getId().equals(g.getId()) && x.getName().equalsIgnoreCase(name))) {
            throw ApiException.invalid("name", "duplicate", "a project with that name already exists in this working group");
        }
        Long id = projectService.createProject(g.getId(), new CreateProjectRequest(name), access.ctx().username).id();
        Project p = projects.findById(id).orElseThrow();
        ProjectExt e = views.ext(p);
        e.description = description;
        e.color = color;
        if (structure != null) applyStructure(p, structure);
        roles.ensureSystemRoles(p);
        activity.event("project.created").project(g.getId(), p.getId()).subject("PROJECT", Ids.enc(Ids.PROJECT, p.getId()), p.getName()).save();
        return p;
    }

    @SuppressWarnings("unchecked")
    public Map<Long, Long> applyStructure(Project p, Map<String, Object> s) {
        Map<Long, Long> columnMap = new HashMap<>();
        Object cols = s.get("columns");
        if (cols instanceof List<?> list && !list.isEmpty()) {
            for (DashboardColumn c : columns.findByProjectIdOrderByPositionAscIdAsc(p.getId())) {
                if (c.getTasks().isEmpty()) {
                    p.getColumns().remove(c);
                    views.dropExt(com.twinchainstudios.ourkanban.api.model.ColumnExt.class, c.getId());
                    columns.delete(c);
                }
            }
            columns.flush();
            int pos = columns.findByProjectIdOrderByPositionAscIdAsc(p.getId()).size();
            Set<String> used = new HashSet<>();
            for (Object o : list) {
                Map<String, Object> m = o instanceof Map<?, ?> mm ? (Map<String, Object>) mm : J.obj("name", String.valueOf(o));
                String name = Objects.toString(m.get("name"), "Column").trim();
                if (name.isEmpty()) name = "Column";
                String unique = name;
                for (int i = 2; !used.add(unique.toLowerCase()); i++) unique = name + " " + i;
                DashboardColumn c = new DashboardColumn();
                c.setName(unique.length() > 255 ? unique.substring(0, 255) : unique);
                c.setPosition(pos++);
                c.setProject(p);
                columns.save(c);
                p.getColumns().add(c);
                ColumnExt e = views.ext(c);
                e.color = (String) m.get("color");
                e.wipLimit = m.get("wipLimit") instanceof Number n ? n.intValue() : null;
                e.done = m.get("isDone") instanceof Boolean b ? b : null;
                if (m.get("id") instanceof String oldId && Ids.tryDec(Ids.COLUMN, oldId) != null) columnMap.put(Ids.tryDec(Ids.COLUMN, oldId), c.getId());
            }
        }
        Object lbls = s.get("labels");
        if (lbls instanceof List<?> list) {
            for (Object o : list) {
                Map<String, Object> m = (Map<String, Object>) o;
                Label l = new Label();
                l.projectId = p.getId();
                l.name = Objects.toString(m.get("name"), "label");
                l.color = Objects.toString(m.get("color"), "#a3a3a3");
                labels.save(l);
                if (m.get("id") instanceof String oldId && Ids.tryDec(Ids.LABEL, oldId) != null) columnMap.put(-Ids.tryDec(Ids.LABEL, oldId), -l.id);
            }
        }
        Object rls = s.get("roles");
        if (rls instanceof List<?> list) {
            roles.ensureSystemRoles(p);
            for (Object o : list) {
                Map<String, Object> m = (Map<String, Object>) o;
                String name = Objects.toString(m.get("name"), "Role");
                if (Perms.SYSTEM_ROLES.containsKey(name)) continue;
                Role r = new Role(name, p);
                roles.setPermissions(r, (List<String>) m.getOrDefault("permissions", List.of()));
                p.getRoles().add(r);
            }
        }
        if (s.get("customFields") instanceof List<?> defs) {
            views.ext(p).customFields = views.writeJson(customFields.parseDefinitions(defs.stream().map(d -> Patch.of((Map<String, Object>) d)).toList()));
        }
        if (s.get("settings") instanceof Map<?, ?> settings) {
            Map<String, Object> clean = new LinkedHashMap<>((Map<String, Object>) settings);
            clean.remove("defaultColumnId");
            views.ext(p).settings = views.writeJson(clean);
        }
        return columnMap;
    }

    // ---------- export ----------

    public Map<String, Object> exportData(Project p, Set<String> include) {
        Map<String, Object> out = J.obj("format", "ourkanban/v1", "exportedAt", Instant.now());
        Map<String, Object> project = views.project(p);
        project.put("structure", structure(p));
        out.put("project", project);
        out.put("columns", columns.findByProjectIdOrderByPositionAscIdAsc(p.getId()).stream().map(c -> views.column(c, views.doneColumnIds(p))).toList());
        out.put("drawers", views.drawers(p));
        out.put("labels", labels.findByProjectIdOrderByName(p.getId()).stream().map(views::label).toList());
        out.put("members", p.getMembers().stream().map(views::member).toList());
        if (include.isEmpty() || include.contains("tasks")) {
            List<Task> all = p.getTasks().stream().sorted(Comparator.comparing(Task::getId)).toList();
            List<Map<String, Object>> mapped = new ArrayList<>(views.tasks(all, Set.of()));
            for (int i = 0; i < all.size(); i++) {
                Long tid = all.get(i).getId();
                Map<String, Object> m = new LinkedHashMap<>(mapped.get(i));
                m.put("checklistItems", checklist.findByTaskIdOrderByPositionAscIdAsc(tid).stream().map(views::checklistItem).toList());
                m.put("comments", comments.findByTaskIdOrderByIdAsc(tid).stream().map(c -> views.comment(c, List.of())).toList());
                mapped.set(i, m);
            }
            out.put("tasks", mapped);
        }
        if (include.isEmpty() || include.contains("events")) {
            out.put("events", eventRepo.findByProjectId(p.getId()).stream().map(views::event).toList());
        }
        if (include.isEmpty() || include.contains("blackboard")) {
            // A flat list: elements that show another board carry its id, so boards nested in
            // each other (even in a cycle) are written exactly once.
            blackboards.main(p);
            out.put("blackboards", p.getBlackboards().stream().map(b -> {
                Map<String, Object> m = views.blackboard(b);
                m.put("elements", b.getElements().stream().map(views::element).toList());
                return m;
            }).toList());
        }
        if (include.contains("activity")) {
            out.put("activity", activityRepo.search(p.getId(), null, null, null, null, null, null, null, null,
                    org.springframework.data.domain.PageRequest.of(0, 10000)).stream().map(a -> activity.toJson(a, false)).toList());
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public StoredFile export(Project p, String format, Set<String> include) {
        String base = p.getName().replaceAll("[^A-Za-z0-9._-]+", "-") + "-" + DateTimeFormatter.ofPattern("yyyyMMdd").withZone(java.time.ZoneOffset.UTC).format(Instant.now());
        Map<String, Object> data = exportData(p, include);
        StoredFile f = switch (format) {
            case "JSON" -> fileStore.store(views.writeJson(data).getBytes(StandardCharsets.UTF_8), base + ".json", "application/json", access.ctx().userId, p.getId());
            case "CSV" -> {
                StringBuilder sb = new StringBuilder(Csv.line("number", "title", "description", "column", "priority", "startDate", "endDate", "assignee", "labels", "status", "createdAt"));
                Map<String, String> colNames = new HashMap<>();
                for (DashboardColumn c : p.getColumns()) colNames.put(Ids.enc(Ids.COLUMN, c.getId()), c.getName());
                Map<String, String> labelNames = new HashMap<>();
                for (Label l : labels.findByProjectIdOrderByName(p.getId())) labelNames.put(Ids.enc(Ids.LABEL, l.id), l.name);
                Map<Long, String> assignees = new HashMap<>();
                for (Task t : p.getTasks()) if (t.getAssignee() != null) assignees.put(t.getId(), t.getAssignee().getDisplayName());
                for (Map<String, Object> t : (List<Map<String, Object>>) data.getOrDefault("tasks", views.tasks(p.getTasks(), Set.of()))) {
                    sb.append(Csv.line(t.get("number"), t.get("title"), t.get("description"), colNames.get((String) t.get("columnId")),
                            t.get("priority"), t.get("startDate"), t.get("endDate"), assignees.get(Ids.tryDec(Ids.TASK, (String) t.get("id"))),
                            String.join(";", ((List<String>) t.get("labelIds")).stream().map(labelNames::get).filter(Objects::nonNull).toList()),
                            t.get("status"), t.get("createdAt")));
                }
                yield fileStore.store(sb.toString().getBytes(StandardCharsets.UTF_8), base + ".csv", "text/csv", access.ctx().userId, p.getId());
            }
            case "ICS" -> fileStore.store(Ics.calendar(p.getName(), eventRepo.findByProjectId(p.getId()), views, p.getTasks()).getBytes(StandardCharsets.UTF_8),
                    base + ".ics", "text/calendar", access.ctx().userId, p.getId());
            default -> throw ApiException.invalid("format", "enum", "must be JSON, CSV or ICS");
        };
        activity.event("project.exported").project(p.getWorkGroup().getId(), p.getId())
                .subject("PROJECT", Ids.enc(Ids.PROJECT, p.getId()), p.getName()).data(J.obj("format", format, "fileId", Ids.enc(Ids.FILE, f.id))).save();
        return f;
    }

    // ---------- import ----------

    /** A parsed import: what will be created. */
    public record ImportPlan(String name, Map<String, Object> structure, List<Map<String, Object>> tasks,
                             List<Map<String, Object>> events, List<Map<String, Object>> blackboards,
                             List<Map<String, Object>> drawers) {
        ImportPlan(String name, Map<String, Object> structure, List<Map<String, Object>> tasks) {
            this(name, structure, tasks, List.of(), List.of(), List.of());
        }

        public Map<String, Object> summary() {
            return J.obj("name", name, "columns", ((List<?>) structure.getOrDefault("columns", List.of())).size(),
                    "labels", ((List<?>) structure.getOrDefault("labels", List.of())).size(),
                    "tasks", tasks.size(), "drawers", drawers.size(), "events", events.size(), "blackboards", blackboards.size(),
                    "blackboardElements", blackboards.stream().mapToInt(b -> elementsOf(b).size()).sum());
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> elementsOf(Map<String, Object> blackboard) {
        return (List<Map<String, Object>>) blackboard.getOrDefault("elements", List.of());
    }

    @SuppressWarnings("unchecked")
    public ImportPlan plan(String source, byte[] content, Map<String, Object> mapping, String nameOverride) {
        String text = new String(content, StandardCharsets.UTF_8);
        switch (source) {
            case "OURKANBAN" -> {
                Object parsed = views.readJson(text);
                if (!(parsed instanceof Map<?, ?> m) || !"ourkanban/v1".equals(m.get("format"))) {
                    throw ApiException.invalid("fileId", "format", "is not an OurKanban JSON export");
                }
                Map<String, Object> data = (Map<String, Object>) m;
                Map<String, Object> project = (Map<String, Object>) data.get("project");
                Map<String, Object> structure = new LinkedHashMap<>((Map<String, Object>) project.getOrDefault("structure", Map.of()));
                // keep old ids so tasks can be remapped
                structure.put("columns", data.getOrDefault("columns", structure.get("columns")));
                structure.put("labels", data.getOrDefault("labels", structure.get("labels")));
                // Exports made when projects had a single board have "blackboard" instead of the list.
                Map<String, Object> single = (Map<String, Object>) data.get("blackboard");
                List<Map<String, Object>> blackboards = (List<Map<String, Object>>) data.getOrDefault("blackboards",
                        single == null ? List.of() : List.of(single));
                return new ImportPlan(nameOverride != null ? nameOverride : (String) project.get("name"), structure,
                        (List<Map<String, Object>>) data.getOrDefault("tasks", List.of()),
                        (List<Map<String, Object>>) data.getOrDefault("events", List.of()),
                        blackboards,
                        (List<Map<String, Object>>) data.getOrDefault("drawers", List.of()));
            }
            case "TRELLO" -> {
                Object parsed = views.readJson(text);
                if (!(parsed instanceof Map<?, ?> m) || !(m.get("lists") instanceof List<?>)) throw ApiException.invalid("fileId", "format", "is not a Trello board export (JSON)");
                Map<String, Object> board = (Map<String, Object>) m;
                List<Object> cols = new ArrayList<>();
                for (Map<String, Object> l : (List<Map<String, Object>>) board.get("lists")) {
                    if (Boolean.TRUE.equals(l.get("closed"))) continue;
                    cols.add(J.obj("id", "trello:" + l.get("id"), "name", l.get("name")));
                }
                List<Object> lbls = new ArrayList<>();
                Map<String, String> trelloColors = Map.of("green", "#22c55e", "yellow", "#eab308", "orange", "#f97316", "red", "#ef4444", "purple", "#8b5cf6", "blue", "#3b82f6");
                for (Map<String, Object> l : (List<Map<String, Object>>) board.getOrDefault("labels", List.of())) {
                    String n = Objects.toString(l.get("name"), "");
                    lbls.add(J.obj("id", "trello:" + l.get("id"), "name", n.isBlank() ? Objects.toString(l.get("color"), "label") : n,
                            "color", trelloColors.getOrDefault(Objects.toString(l.get("color"), ""), "#a3a3a3")));
                }
                Map<String, List<Map<String, Object>>> checks = new HashMap<>();
                for (Map<String, Object> c : (List<Map<String, Object>>) board.getOrDefault("checklists", List.of())) {
                    for (Map<String, Object> item : (List<Map<String, Object>>) c.getOrDefault("checkItems", List.of())) {
                        checks.computeIfAbsent((String) c.get("idCard"), k -> new ArrayList<>())
                                .add(J.obj("text", item.get("name"), "done", "complete".equals(item.get("state"))));
                    }
                }
                List<Map<String, Object>> tasks = new ArrayList<>();
                for (Map<String, Object> card : (List<Map<String, Object>>) board.getOrDefault("cards", List.of())) {
                    if (Boolean.TRUE.equals(card.get("closed"))) continue;
                    String due = card.get("due") == null ? null : card.get("due").toString().substring(0, 10);
                    tasks.add(J.obj("title", card.get("name"), "description", card.get("desc"), "columnId", "trello:" + card.get("idList"),
                            "endDate", due, "labelIds", ((List<String>) card.getOrDefault("idLabels", List.of())).stream().map(x -> "trello:" + x).toList(),
                            "checklistItems", checks.getOrDefault((String) card.get("id"), List.of())));
                }
                return new ImportPlan(nameOverride != null ? nameOverride : Objects.toString(board.get("name"), "Trello import"),
                        J.obj("columns", cols, "labels", lbls), tasks);
            }
            case "CSV", "JIRA" -> {
                List<List<String>> rows = Csv.parse(text);
                if (rows.size() < 2) throw ApiException.invalid("fileId", "format", "must be a CSV file with a header row and at least one task");
                List<String> header = rows.get(0).stream().map(String::trim).toList();
                Map<String, String> defaults = source.equals("JIRA")
                        ? Map.of("title", "Summary", "description", "Description", "column", "Status", "priority", "Priority", "endDate", "Due date", "labels", "Labels")
                        : Map.of("title", "title", "description", "description", "column", "column", "priority", "priority", "startDate", "startDate", "endDate", "endDate", "labels", "labels");
                Map<String, Integer> idx = new HashMap<>();
                for (String field : List.of("title", "description", "column", "priority", "startDate", "endDate", "labels")) {
                    String headerName = mapping != null && mapping.get(field) instanceof String s ? s : defaults.get(field);
                    if (headerName == null) continue;
                    for (int i = 0; i < header.size(); i++) if (header.get(i).equalsIgnoreCase(headerName)) idx.put(field, i);
                }
                if (!idx.containsKey("title")) throw ApiException.invalid("mapping", "missing_title", "could not find the title column; set mapping.title to its header");
                LinkedHashSet<String> colNames = new LinkedHashSet<>();
                LinkedHashSet<String> labelNames = new LinkedHashSet<>();
                List<Map<String, Object>> tasks = new ArrayList<>();
                for (List<String> row : rows.subList(1, rows.size())) {
                    String title = get(row, idx.get("title"));
                    if (title == null || title.isBlank()) continue;
                    String col = Optional.ofNullable(get(row, idx.get("column"))).filter(s -> !s.isBlank()).orElse("To do");
                    colNames.add(col);
                    List<String> lbl = Optional.ofNullable(get(row, idx.get("labels"))).map(s -> Arrays.stream(s.split("[;,\\s]+")).filter(x -> !x.isBlank()).toList()).orElse(List.of());
                    labelNames.addAll(lbl);
                    tasks.add(J.obj("title", title.length() > 255 ? title.substring(0, 255) : title,
                            "description", get(row, idx.get("description")), "columnId", "name:" + col,
                            "priority", priority(get(row, idx.get("priority"))), "startDate", date(get(row, idx.get("startDate"))),
                            "endDate", date(get(row, idx.get("endDate"))), "labelIds", lbl.stream().map(x -> "name:" + x).toList()));
                }
                List<Object> cols = colNames.stream().map(n -> (Object) J.obj("id", "name:" + n, "name", n)).toList();
                List<Object> lbls = labelNames.stream().map(n -> (Object) J.obj("id", "name:" + n, "name", n, "color", "#a3a3a3")).toList();
                return new ImportPlan(nameOverride != null ? nameOverride : (source.equals("JIRA") ? "Jira import" : "CSV import"),
                        J.obj("columns", cols, "labels", lbls), tasks);
            }
            default -> throw ApiException.invalid("source", "enum", "must be OURKANBAN, CSV, TRELLO or JIRA");
        }
    }

    private static String get(List<String> row, Integer i) {
        return i == null || i >= row.size() ? null : row.get(i).trim();
    }

    private static String priority(String s) {
        if (s == null) return null;
        return switch (s.trim().toLowerCase()) {
            case "highest", "critical", "blocker", "urgent" -> "CRITICAL";
            case "high", "major" -> "HIGH";
            case "low", "lowest", "minor", "trivial" -> "LOW";
            case "medium", "normal" -> "MEDIUM";
            default -> null;
        };
    }

    private static String date(String s) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim();
        if (t.matches("\\d{4}-\\d{2}-\\d{2}.*")) return t.substring(0, 10);
        for (String pattern : List.of("dd/MMM/yy", "d/MMM/yy", "dd/MM/yyyy", "MM/dd/yyyy", "d/M/yyyy")) {
            try {
                return java.time.LocalDate.parse(t.split(" ")[0], DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)).toString();
            } catch (Exception ignored) {
                // try the next format
            }
        }
        return null;
    }

    /** Creates the project described by the plan. Old column/label ids map to the new ones. */
    @SuppressWarnings("unchecked")
    public Project runImport(WorkGroup g, ImportPlan plan, Set<String> include) {
        String name = plan.name() == null || plan.name().isBlank() ? "Imported project" : plan.name();
        String unique = name;
        Set<String> existing = new HashSet<>();
        for (Project x : g.getProjects()) existing.add(x.getName().toLowerCase());
        for (int i = 2; existing.contains(unique.toLowerCase()); i++) unique = name + " (" + i + ")";

        Map<String, Object> structure = new LinkedHashMap<>(plan.structure());
        Project p = create(g, unique, null, null, null);
        // Columns and labels: create, remembering old id -> new id.
        Map<String, Long> colMap = new HashMap<>();
        Map<String, Long> labelMap = new HashMap<>();
        Object cols = structure.remove("columns");
        Object lbls = structure.remove("labels");
        applyStructure(p, J.obj("columns", cols));
        List<DashboardColumn> created = columns.findByProjectIdOrderByPositionAscIdAsc(p.getId());
        if (cols instanceof List<?> list) {
            for (int i = 0; i < list.size() && i < created.size(); i++) {
                Object id = ((Map<String, Object>) list.get(i)).get("id");
                if (id != null) colMap.put(id.toString(), created.get(i).getId());
            }
        }
        if (lbls instanceof List<?> list && (include.isEmpty() || include.contains("labels"))) {
            for (Object o : list) {
                Map<String, Object> m = (Map<String, Object>) o;
                Label l = new Label();
                l.projectId = p.getId();
                l.name = Objects.toString(m.get("name"), "label");
                l.color = Objects.toString(m.get("color"), "#a3a3a3");
                labels.save(l);
                if (m.get("id") != null) labelMap.put(m.get("id").toString(), l.id);
            }
        }
        applyStructure(p, structure);
        Long firstCol = created.isEmpty() ? null : created.get(0).getId();

        if (include.isEmpty() || include.contains("tasks")) {
            Map<String, Long> drawerMap = new HashMap<>();
            for (Map<String, Object> d : plan.drawers()) {
                Patch b = Patch.of(d);
                TaskDrawer drawer = drawers.create(p, b.requireStr("name"), b.date("startDate"), b.date("endDate"));
                if (d.get("id") != null) drawerMap.put(d.get("id").toString(), drawer.getId());
            }
            for (Map<String, Object> t : plan.tasks()) {
                Long colId = colMap.getOrDefault(Objects.toString(t.get("columnId"), ""), firstCol);
                List<String> labelIds = ((List<Object>) t.getOrDefault("labelIds", List.of())).stream()
                        .map(x -> labelMap.get(x.toString())).filter(Objects::nonNull).map(id -> Ids.enc(Ids.LABEL, id)).toList();
                Map<String, Object> body = J.obj("title", t.get("title"), "description", t.get("description"),
                        "priority", t.get("priority"), "columnId", colId == null ? null : Ids.enc(Ids.COLUMN, colId),
                        "drawerId", Ids.enc(Ids.DRAWER, drawerMap.get(Objects.toString(t.get("drawerId"), ""))),
                        "startDate", t.get("startDate"), "endDate", t.get("endDate"), "labelIds", labelIds,
                        "estimate", t.get("estimate"));
                Task task = taskOps.create(p, Patch.of(body));
                int pos = 0;
                for (Map<String, Object> c : (List<Map<String, Object>>) t.getOrDefault("checklistItems", List.of())) {
                    ChecklistItem item = new ChecklistItem();
                    item.taskId = task.getId();
                    item.text = Objects.toString(c.get("text"), "");
                    item.done = Boolean.TRUE.equals(c.get("done"));
                    item.position = pos++;
                    checklist.save(item);
                }
                for (Map<String, Object> c : (List<Map<String, Object>>) t.getOrDefault("comments", List.of())) {
                    Comment cm = new Comment();
                    cm.taskId = task.getId();
                    cm.projectId = p.getId();
                    cm.authorMemberId = access.member(p).getId();
                    cm.body = Objects.toString(c.get("body"), "");
                    comments.save(cm);
                }
            }
        }
        if (include.isEmpty() || include.contains("events")) {
            for (Map<String, Object> ev : plan.events()) {
                Map<String, Object> body = new LinkedHashMap<>(ev);
                body.remove("id");
                body.put("attendeeIds", List.of());
                body.put("linkedTaskIds", List.of());
                eventOps.create(p, Patch.of(body));
            }
        }
        if (include.isEmpty() || include.contains("blackboard")) importBlackboards(p, plan.blackboards());
        activity.event("project.imported").project(g.getId(), p.getId()).subject("PROJECT", Ids.enc(Ids.PROJECT, p.getId()), p.getName())
                .data(plan.summary()).save();
        return p;
    }

    /** Creates every board first, so elements can show boards that come later in the list. */
    @SuppressWarnings("unchecked")
    private void importBlackboards(Project p, List<Map<String, Object>> source) {
        if (source.isEmpty()) return;
        if (source.size() > BlackboardOps.MAX_BOARDS) {
            throw ApiException.invalid("fileId", "too_many_blackboards", "has more than " + BlackboardOps.MAX_BOARDS + " blackboards");
        }
        Map<String, Object> mainSource = source.stream().filter(m -> Boolean.TRUE.equals(m.get("main"))).findFirst().orElse(source.get(0));
        List<Blackboard> created = new ArrayList<>();
        Map<String, Blackboard> byOldId = new HashMap<>();
        for (Map<String, Object> m : source) {
            String name = m.get("name") instanceof String n && !n.isBlank() ? n.trim() : null;
            if (name != null && name.length() > Blackboard.MAX_NAME_LENGTH) name = name.substring(0, Blackboard.MAX_NAME_LENGTH);
            Blackboard b;
            if (m == mainSource) {
                b = blackboards.main(p);
                b.setName(name);
            } else {
                b = blackboards.create(p, name, access.ctx().userId);
            }
            BlackboardOps.applyBounds(b, (Map<String, Object>) m.get("bounds"));
            created.add(b);
            if (m.get("id") != null) byOldId.put(m.get("id").toString(), b);
        }
        ProjectMember me = access.member(p);
        for (int i = 0; i < created.size(); i++) {
            Blackboard b = created.get(i);
            for (Map<String, Object> el : elementsOf(source.get(i))) {
                AttachmentType type = AttachmentType.valueOf(Objects.toString(el.get("attachmentType"), "NONE"));
                if (type == AttachmentType.IMAGE || type == AttachmentType.PDF) continue; // binary files are not copied
                BlackboardElement e = new BlackboardElement();
                if (type == AttachmentType.BLACKBOARD_REFERENCE) {
                    Object target = el.get("reference") instanceof Map<?, ?> ref ? ref.get("id") : null;
                    e.setLinkedBlackboard(byOldId.get(String.valueOf(target)));
                    if (e.getLinkedBlackboard() == null) continue;
                }
                e.setBlackboard(b);
                e.setCreator(me);
                e.setAttachmentType(type);
                e.setRow(el.get("row") instanceof Number n ? n.intValue() : null);
                e.setCol(el.get("col") instanceof Number n ? n.intValue() : null);
                e.setShelfPosition(el.get("shelfPosition") instanceof Number n ? n.intValue() : 0);
                e.setWidth(((Number) el.getOrDefault("width", 1)).intValue());
                e.setHeight(((Number) el.getOrDefault("height", 1)).intValue());
                e.setTextContent((String) el.get("text"));
                if (el.get("link") instanceof Map<?, ?> link) e.setLinkUrl((String) link.get("url"));
                elements.save(e);
                b.getElements().add(e);
            }
        }
    }

    public byte[] fileContent(StoredFile f) {
        return fileStore.read(f);
    }

    public StoredFile readableFile(String fileId) {
        StoredFile f = files.findById(Ids.dec(Ids.FILE, fileId)).orElseThrow(() -> ApiException.notFound("File"));
        if (!f.ownerUserId.equals(access.ctx().userId)) {
            if (f.projectId == null) throw ApiException.notFound("File");
            access.projectById(f.projectId, "PROJECT_VIEW");
        }
        return f;
    }
}
