package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiContext;
import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.model.ProjectExt;
import com.twinchainstudios.ourkanban.api.model.StoredFile;
import com.twinchainstudios.ourkanban.api.repo.ProjectExtRepo;
import com.twinchainstudios.ourkanban.api.repo.StoredFileRepo;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.Permission;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.ProjectMember;
import com.twinchainstudios.ourkanban.model.domain.Role;
import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Set;

/**
 * Resolves public ids to entities and enforces who may touch them: working-group
 * membership, project role permissions and API key restrictions. Objects the caller cannot
 * see are reported as 404 so ids cannot be probed.
 */
@Service
public class Access {

    private final UserRepository users;
    private final WorkGroupRepository groups;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final ProjectExtRepo projectExt;
    private final StoredFileRepo files;

    public Access(UserRepository users, WorkGroupRepository groups, ProjectRepository projects,
                  ProjectMemberRepository members, ProjectExtRepo projectExt, StoredFileRepo files) {
        this.users = users;
        this.groups = groups;
        this.projects = projects;
        this.members = members;
        this.projectExt = projectExt;
        this.files = files;
    }

    public ApiContext ctx() {
        return ApiContext.require();
    }

    public User me() {
        return users.findById(ctx().userId).orElseThrow(() -> new ApiException(401, "unauthenticated", "User no longer exists"));
    }

    public WorkGroup group(String id) {
        WorkGroup g = groups.findById(Ids.dec(Ids.WORKGROUP, id)).orElseThrow(() -> ApiException.notFound("Working group"));
        if (!g.hasMember(ctx().userId)) throw ApiException.notFound("Working group");
        ctx().checkWorkGroup(g.getId());
        return g;
    }

    public WorkGroup leaderGroup(String id) {
        WorkGroup g = group(id);
        if (!g.isLeader(ctx().userId)) throw ApiException.forbidden("Only the working group leader can do this");
        return g;
    }

    /** A file the caller may read: one of their own, or of a project they are in. */
    public StoredFile file(String id) {
        StoredFile f = files.findById(Ids.dec(Ids.FILE, id)).orElseThrow(() -> ApiException.notFound("File"));
        if (f.projectId != null) projectById(f.projectId, "PROJECT_VIEW");
        else if (!f.ownerUserId.equals(ctx().userId)) throw ApiException.notFound("File");
        return f;
    }

    /** Loads a project the caller can see and checks one permission (or none when null). */
    public Project project(String id, String permission) {
        return projectById(Ids.dec(Ids.PROJECT, id), permission);
    }

    public Project projectById(Long projectId, String permission) {
        Project p = projects.findById(projectId).orElseThrow(() -> ApiException.notFound("Project"));
        if (!p.getWorkGroup().hasMember(ctx().userId)) throw ApiException.notFound("Project");
        ctx().checkProject(p.getId(), p.getWorkGroup().getId());
        if (permission != null) require(p, permission);
        return p;
    }

    /** Like {@link #project} but also refuses archived (read-only) projects. */
    public Project writable(String id, String permission) {
        Project p = project(id, permission);
        requireNotArchived(p);
        return p;
    }

    public void requireNotArchived(Project p) {
        if (projectExt.findById(p.getId()).map(e -> e.archived).orElse(false)) {
            throw new ApiException(409, "project_archived", "This project is archived and read-only. Unarchive it first.");
        }
    }

    public boolean canSee(Project p) {
        ApiContext c = ctx();
        if (!p.getWorkGroup().hasMember(c.userId)) return false;
        if (c.keyProjectIds != null && !c.keyProjectIds.contains(p.getId())) return false;
        return c.keyWorkGroupIds == null || c.keyWorkGroupIds.contains(p.getWorkGroup().getId());
    }

    public void require(Project p, String permission) {
        if (!permissions(p, ctx().userId).contains(permission)) {
            throw new ApiException(403, "forbidden", "You need the " + permission + " permission in this project")
                    .with("requiredPermission", permission);
        }
    }

    public boolean has(Project p, String permission) {
        return permissions(p, ctx().userId).contains(permission);
    }

    public Set<String> permissions(Project p, Long userId) {
        if (p.getWorkGroup().isLeader(userId)) return Perms.ALL;
        ProjectMember m = members.findByProjectIdAndUserId(p.getId(), userId).orElse(null);
        if (m == null) return p.getWorkGroup().hasMember(userId) ? Perms.DEFAULT_MEMBER : Set.of();
        return memberPermissions(m);
    }

    public Set<String> memberPermissions(ProjectMember m) {
        if (m.isPlaceholder()) return Set.of();
        if (m.getProject().getWorkGroup().isLeader(m.accountId())) return Perms.ALL;
        if (m.getRoles() == null || m.getRoles().isEmpty()) return Perms.DEFAULT_MEMBER;
        Set<String> out = new HashSet<>();
        for (Role r : m.getRoles()) for (Permission perm : r.getPermissions()) out.add(perm.getCode());
        return out;
    }

    /** The caller's membership row in the project (created on demand for group members). */
    public ProjectMember member(Project p) {
        return members.findByProjectIdAndUserId(p.getId(), ctx().userId).orElseGet(() -> {
            ProjectMember m = new ProjectMember();
            m.setProject(p);
            User u = me();
            m.setUser(u);
            m.setDisplayName(u.getUsername());
            m.setProfilePicture(u.getProfilePicture());
            return members.save(m);
        });
    }

    public ProjectMember memberInProject(Project p, Long memberId, String field) {
        return members.findById(memberId).filter(m -> m.getProject().getId().equals(p.getId()))
                .orElseThrow(() -> field == null ? ApiException.notFound("Member")
                        : ApiException.invalid(field, "not_found", "refers to a member that is not in this project"));
    }

    public ProjectExt projectExt(Project p) {
        return projectExt.findById(p.getId()).orElseGet(() -> {
            ProjectExt e = new ProjectExt();
            e.project = p;
            return projectExt.save(e);
        });
    }
}
