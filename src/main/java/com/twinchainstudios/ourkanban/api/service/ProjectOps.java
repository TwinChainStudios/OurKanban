package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.dto.domain.projects.CreateProjectRequest;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.*;
import com.twinchainstudios.ourkanban.service.domain.ProjectService;
import org.springframework.stereotype.Service;

import java.util.*;

/** Creation of projects, from scratch or from structures and templates. */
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
    private final DashboardColumnRepository columns;
    private final LabelRepo labels;
    private final TemplateRepo templates;
    private final Views views;
    private final Access access;
    private final RoleOps roles;
    private final CustomFields customFields;
    private final ActivityService activity;

    public ProjectOps(ProjectService projectService, ProjectRepository projects, DashboardColumnRepository columns,
                      LabelRepo labels, TemplateRepo templates, Views views, Access access, RoleOps roles,
                      CustomFields customFields, ActivityService activity) {
        this.projectService = projectService;
        this.projects = projects;
        this.columns = columns;
        this.labels = labels;
        this.templates = templates;
        this.views = views;
        this.access = access;
        this.roles = roles;
        this.customFields = customFields;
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
}
