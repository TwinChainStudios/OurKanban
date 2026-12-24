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
    private final FileStore fileStore;

    public ThemeOps(ProjectThemeRepo themes, ProjectThemePackageRepo packages, Access access, ActivityService activity, LiveSync live,
                    FileStore fileStore) {
        this.fileStore = fileStore;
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

    /** For links signed by {@link FileStore#signature}, which need no caller. */
    public ProjectTheme findSigned(String projectId, String themeId, String expires, String token) {
        Long id = Ids.dec(Ids.THEME, themeId);
        if (!fileStore.validSignature("theme:" + id, expires, token)) throw new ApiException(403, "invalid_signature", "The link is invalid or has expired");
        Long project = Ids.dec(Ids.PROJECT, projectId);
        return themes.findById(id).filter(t -> t.projectId.equals(project)).orElseThrow(() -> ApiException.notFound("Theme"));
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

    /**
     * Adds a theme that came with a project from elsewhere. It is checked like any upload, because
     * the file may have been edited, and it is not active: a member does that after seeing what it is.
     */
    public ProjectTheme restore(Project p, byte[] zip, String name, String description, ProjectMember uploadedBy, Instant createdAt) {
        ThemePackage content = ThemePackage.read(zip, null);
        ProjectTheme t = new ProjectTheme();
        t.name = name != null ? name : content.name != null ? content.name : "Theme";
        t.description = description;
        t.uploadedByMemberId = uploadedBy.getId();
        t.uploadedByName = uploadedBy.getDisplayName();
        if (createdAt != null) t.createdAt = createdAt;
        save(p, t, content);
        return t;
    }
}
