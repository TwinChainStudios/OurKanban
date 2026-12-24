package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.ProjectExt;
import com.twinchainstudios.ourkanban.api.model.ProjectTheme;
import com.twinchainstudios.ourkanban.api.model.ProjectThemePackage;
import com.twinchainstudios.ourkanban.api.repo.ProjectThemePackageRepo;
import com.twinchainstudios.ourkanban.api.repo.ProjectThemeRepo;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.ProjectMember;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

/** Themes of a project: uploads, the history of them and which one is active. */
@Service
public class ThemeOps {

    public static final int MAX_THEMES = 50;

    private final ProjectThemeRepo themes;
    private final ProjectThemePackageRepo packages;
    private final Access access;
    private final ActivityService activity;
    private final LiveSync live;

    public ThemeOps(ProjectThemeRepo themes, ProjectThemePackageRepo packages, Access access, ActivityService activity, LiveSync live) {
        this.themes = themes;
        this.packages = packages;
        this.access = access;
        this.activity = activity;
        this.live = live;
    }

    public List<ProjectTheme> list(Project p) {
        return themes.findByProjectIdOrderByIdDesc(p.getId());
    }

    public ProjectTheme find(Project p, String themeId) {
        return themes.findById(Ids.dec(Ids.THEME, themeId)).filter(t -> t.projectId.equals(p.getId()))
                .orElseThrow(() -> ApiException.notFound("Theme"));
    }

    /** The theme that is active, or null. */
    public ProjectTheme active(Project p) {
        Long id = access.projectExt(p).activeThemeId;
        return id == null ? null : themes.findById(id).orElse(null);
    }

    public byte[] zip(ProjectTheme t) {
        return packages.findById(t.id).orElseThrow(() -> ApiException.notFound("Theme content")).data;
    }

    public ThemePackage read(ProjectTheme t) {
        return ThemePackage.read(zip(t), null);
    }

    public ProjectTheme create(Project p, ThemePackage content, String name, String description) {
        ProjectMember author = access.member(p);
        ProjectTheme t = new ProjectTheme();
        t.name = name != null ? name : content.name != null ? content.name : "Theme";
        t.description = description != null ? description : content.description;
        t.uploadedByMemberId = author.getId();
        t.uploadedByName = author.getDisplayName();
        save(p, t, content);
        log("theme.created", p, t, null, J.obj("size", t.size, "files", content.files.size()));
        return t;
    }

    private void save(Project p, ProjectTheme t, ThemePackage content) {
        if (themes.countByProjectId(p.getId()) >= MAX_THEMES) {
            throw ApiException.conflict("A project can keep " + MAX_THEMES + " themes. Delete an old one first.");
        }
        byte[] zip = content.toZip();
        t.projectId = p.getId();
        t.sha256 = Hashing.sha256(zip);
        t.size = zip.length;
        themes.save(t);
        ProjectThemePackage data = new ProjectThemePackage();
        data.theme = t;
        data.data = zip;
        packages.save(data);
    }

    public void rename(Project p, ProjectTheme t, String name, String description) {
        Diff d = new Diff();
        d.put("name", t.name, name);
        d.put("description", t.description, description);
        t.name = name;
        t.description = description;
        log("theme.updated", p, t, d, null);
    }

    /** Shows a theme to everyone in the project, or the normal look with null. */
    public void activate(Project p, ProjectTheme t) {
        ProjectExt e = access.projectExt(p);
        Long id = t == null ? null : t.id;
        if (Objects.equals(e.activeThemeId, id)) return;
        ProjectTheme before = active(p);
        e.activeThemeId = id;
        e.revision++;
        e.updatedAt = Instant.now();
        if (t != null) {
            t.lastActivatedAt = Instant.now();
            log("theme.activated", p, t, null, null);
        } else if (before != null) {
            log("theme.deactivated", p, before, null, null);
        }
        live.themeChanged(p.getId(), id);
    }

    public void delete(Project p, ProjectTheme t) {
        if (t.id.equals(access.projectExt(p).activeThemeId)) activate(p, null);
        log("theme.deleted", p, t, null, null);
        packages.deleteById(t.id);
        packages.flush();
        themes.delete(t);
    }

    private void log(String event, Project p, ProjectTheme t, Diff changes, Map<String, Object> data) {
        activity.event(event).project(p.getWorkGroup().getId(), p.getId())
                .subject("THEME", Ids.enc(Ids.THEME, t.id), t.name).changes(changes).data(data).save();
    }

    public Map<String, Object> view(Project p, ProjectTheme t) {
        return J.obj(
                "id", Ids.enc(Ids.THEME, t.id),
                "projectId", Ids.enc(Ids.PROJECT, t.projectId),
                "name", t.name,
                "description", t.description,
                "active", t.id.equals(access.projectExt(p).activeThemeId),
                "uploadedById", Ids.enc(Ids.MEMBER, t.uploadedByMemberId),
                "uploadedBy", t.uploadedByName,
                "size", t.size,
                "sha256", t.sha256,
                "createdAt", t.createdAt,
                "lastActivatedAt", t.lastActivatedAt);
    }

    // ---------- project export and import ----------

    /** Every theme of a project, oldest first, to put in an export. */
    public List<Map<String, Object>> exportThemes(Project p) {
        Long active = access.projectExt(p).activeThemeId;
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProjectTheme t : list(p)) {
            out.add(J.obj("name", t.name, "description", t.description, "uploadedBy", t.uploadedByName, "createdAt", t.createdAt,
                    "active", t.id.equals(active), "package", Base64.getEncoder().encodeToString(zip(t))));
        }
        Collections.reverse(out);
        return out;
    }

    /**
     * Adds exported themes to a project. They are checked like any upload, because the export may
     * have been edited, and none becomes active: a member does that after seeing what they are.
     */
    public void importThemes(Project p, List<Map<String, Object>> exported) {
        for (Map<String, Object> item : exported) {
            byte[] zip;
            try {
                zip = Base64.getDecoder().decode(String.valueOf(item.get("package")));
            } catch (IllegalArgumentException e) {
                throw ApiException.invalid("themes", "package", "contains a theme that can't be read");
            }
            ThemePackage content = ThemePackage.read(zip, null);
            ProjectTheme t = new ProjectTheme();
            t.name = limited(item.get("name"), 100, content.name != null ? content.name : "Theme");
            t.description = limited(item.get("description"), 1000, null);
            t.uploadedByName = limited(item.get("uploadedBy"), 255, null);
            try {
                t.createdAt = Instant.parse(String.valueOf(item.get("createdAt")));
            } catch (java.time.format.DateTimeParseException e) {
                t.createdAt = Instant.now();
            }
            save(p, t, content);
        }
    }

    private static String limited(Object value, int max, String fallback) {
        if (!(value instanceof String s) || s.isBlank()) return fallback;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
