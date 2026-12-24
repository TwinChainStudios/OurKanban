package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.MemberExt;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.api.transfer.TemporaryNames;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.RoleRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/v1")
@Transactional
public class MembersController {

    private final Access access;
    private final Views views;
    private final ProjectMemberRepository members;
    private final RoleRepository roleRepo;
    private final TaskRepository tasks;
    private final UserRepository users;
    private final RoleOps roles;
    private final ActivityService activity;
    private final LiveSync live;
    private final TemporaryNames temporaryNames;
    private final Notifier notifier;

    public MembersController(Access access, Views views, ProjectMemberRepository members, RoleRepository roleRepo,
                             TaskRepository tasks, UserRepository users, RoleOps roles, ActivityService activity, LiveSync live,
                             TemporaryNames temporaryNames, Notifier notifier) {
        this.access = access;
        this.views = views;
        this.members = members;
        this.roleRepo = roleRepo;
        this.tasks = tasks;
        this.users = users;
        this.roles = roles;
        this.activity = activity;
        this.live = live;
        this.temporaryNames = temporaryNames;
        this.notifier = notifier;
    }

    private void log(String event, Project p, String type, String id, String label, Diff d) {
        activity.event(event).project(p.getWorkGroup().getId(), p.getId()).subject(type, id, label).changes(d).save();
    }

    @GetMapping("/permissions")
    @RequireScope("members:read")
    public Map<String, Object> permissions() {
        return ListQuery.all(Perms.CATALOG.entrySet().stream().map(e -> (Object) J.obj("code", e.getKey(), "description", e.getValue())).toList());
    }

    @GetMapping("/projects/{projectId}/members")
    @RequireScope("members:read")
    public Map<String, Object> list(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ListQuery q = ListQuery.of(req);
        Long roleId = q.param("roleId") == null ? null : Ids.dec(Ids.ROLE, q.param("roleId"));
        String term = q.param("q") == null ? null : q.param("q").toLowerCase();
        List<ProjectMember> list = members.findByProjectId(p.getId()).stream()
                .filter(m -> roleId == null || m.getRoles().stream().anyMatch(r -> r.getId().equals(roleId)))
                .filter(m -> term == null || m.getDisplayName().toLowerCase().contains(term) || m.getName().toLowerCase().contains(term))
                .sorted(Comparator.comparing(ProjectMember::getId)).toList();
        return q.page(list, Map.of("displayName", ListQuery.by(ProjectMember::getDisplayName)), views::member);
    }

    @GetMapping("/projects/{projectId}/members/me")
    @RequireScope("members:read")
    public Map<String, Object> me(@PathVariable String projectId) {
        Project p = access.project(projectId, null);
        Map<String, Object> m = views.member(access.member(p));
        m.put("permissions", access.permissions(p, access.ctx().userId).stream().sorted().toList());
        if (access.ctx().isScoped()) m.put("tokenScopes", access.ctx().scopes.stream().sorted().toList());
        return m;
    }

    @PostMapping("/projects/{projectId}/members")
    @RequireScope("members:write")
    public ResponseEntity<Object> add(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "MEMBER_ADD");
        Patch b = new Patch(body);
        List<Long> userIds = b.ids("userIds", Ids.USER);
        if (userIds == null || userIds.isEmpty()) throw ApiException.invalid("userIds", "required", "must list at least one user");
        List<Role> rs = roleList(p, b);
        List<Object> out = new ArrayList<>();
        for (Long uid : new LinkedHashSet<>(userIds)) {
            if (!p.getWorkGroup().hasMember(uid)) throw ApiException.invalid("userIds", "not_member", "users must belong to the working group first (invite them)");
            ProjectMember m = members.findByProjectIdAndUserId(p.getId(), uid).orElse(null);
            boolean created = m == null;
            if (created) {
                User u = users.findById(uid).orElseThrow();
                m = new ProjectMember();
                m.setProject(p);
                m.setUser(u);
                m.setDisplayName(u.getUsername());
                m.setProfilePicture(u.getProfilePicture());
                members.save(m);
                p.getMembers().add(m);
            }
            if (rs != null) roles.assign(m, rs);
            if (created || rs != null) log(created ? "member.added" : "member.updated", p, "MEMBER", Ids.enc(Ids.MEMBER, m.getId()), m.getDisplayName(), null);
            out.add(views.member(m));
        }
        return ResponseEntity.status(201).body(ListQuery.all(out));
    }

    private List<Role> roleList(Project p, Patch b) {
        List<String> ids = b.strList("roleIds");
        if (ids == null) return null;
        roles.ensureSystemRoles(p);
        List<Role> out = new ArrayList<>();
        for (String id : ids) out.add(roles.find(p, id, "roleIds"));
        return out;
    }

    private ProjectMember find(Project p, String memberId) {
        return access.memberInProject(p, Ids.dec(Ids.MEMBER, memberId), null);
    }

    @GetMapping("/projects/{projectId}/members/{memberId}")
    @RequireScope("members:read")
    public Map<String, Object> get(@PathVariable String projectId, @PathVariable String memberId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        return views.member(find(p, memberId));
    }

    @PatchMapping("/projects/{projectId}/members/{memberId}")
    @RequireScope("members:write")
    public Map<String, Object> update(@PathVariable String projectId, @PathVariable String memberId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "PROJECT_VIEW");
        ProjectMember m = find(p, memberId);
        boolean self = m.belongsTo(access.ctx().userId);
        Patch b = new Patch(body);
        Diff d = new Diff();
        if (b.has("displayName")) {
            if (!self) access.require(p, "MEMBER_EDIT");
            String v = b.requireStr("displayName");
            if (v.length() > 100) throw ApiException.invalid("displayName", "too_long", "must be at most 100 characters");
            d.put("displayName", m.getDisplayName(), v);
            m.setDisplayName(v);
        }
        if (b.has("avatarUrl")) {
            if (!self) access.require(p, "MEMBER_EDIT");
            String v = b.str("avatarUrl", 500);
            if (v != null && !v.matches("(?i)https://\\S+|/uploads/\\S+")) throw ApiException.invalid("avatarUrl", "format", "must be an https URL");
            MemberExt e = views.ext(m);
            d.put("avatarUrl", e.avatarUrl, v);
            e.avatarUrl = v;
        }
        if (b.has("roleIds")) {
            access.require(p, "ROLE_MANAGE");
            if (m.isPlaceholder()) throw ApiException.invalid("roleIds", "placeholder", "a temporary name cannot have roles");
            // The leader always keeps full rights; roles are informative for them.
            List<Role> rs = Optional.ofNullable(roleList(p, b)).orElse(List.of());
            d.put("roleIds", m.getRoles().stream().map(r -> Ids.enc(Ids.ROLE, r.getId())).sorted().toList(), rs.stream().map(r -> Ids.enc(Ids.ROLE, r.getId())).sorted().toList());
            roles.assign(m, rs);
        }
        log("member.updated", p, "MEMBER", memberId, m.getDisplayName(), d);
        return views.member(m);
    }

    @DeleteMapping("/projects/{projectId}/members/{memberId}")
    @RequireScope("members:write")
    public ResponseEntity<Object> remove(@PathVariable String projectId, @PathVariable String memberId,
                                         @RequestParam(required = false) String reassignTo, @RequestParam(defaultValue = "false") boolean dryRun) {
        Project p = access.writable(projectId, "MEMBER_REMOVE");
        ProjectMember m = find(p, memberId);
        if (p.getWorkGroup().isLeader(m.accountId())) throw ApiException.conflict("The working group leader cannot be removed from its projects");
        Map<String, Object> impact = removeMember(p, m, reassignTo);
        return DryRun.finish(dryRun, 204, dryRun ? J.obj("wouldRemove", impact) : null);
    }

    private Map<String, Object> removeMember(Project p, ProjectMember m, String reassignTo) {
        ProjectMember target = reassignTo == null ? null : access.memberInProject(p, Ids.dec(Ids.MEMBER, reassignTo), "reassignTo");
        if (target != null && target.getId().equals(m.getId())) throw ApiException.invalid("reassignTo", "same_member", "must be another member");
        int reassigned = 0, authored = 0;
        ProjectMember fallbackAuthor = target != null ? target
                : members.findByProjectIdAndUserId(p.getId(), p.getWorkGroup().getLeader().getId()).orElse(null);
        for (Task t : new ArrayList<>(p.getTasks())) {
            boolean changed = false;
            if (t.getAssignee() != null && t.getAssignee().getId().equals(m.getId())) {
                t.setAssignee(target);
                reassigned++;
                changed = true;
            }
            if (t.getAuthor() != null && t.getAuthor().getId().equals(m.getId())) {
                t.setAuthor(fallbackAuthor);
                authored++;
                changed = true;
            }
            if (changed) {
                tasks.save(t);
                live.task(t);
            }
        }
        for (Event e : p.getEvents()) if (e.getAuthor() != null && e.getAuthor().getId().equals(m.getId())) e.setAuthor(fallbackAuthor);
        for (Blackboard board : p.getBlackboards()) {
            for (BlackboardElement el : board.getElements()) {
                if (el.getCreator() != null && el.getCreator().getId().equals(m.getId())) el.setCreator(fallbackAuthor);
            }
        }
        roles.assign(m, List.of());
        log("member.removed", p, "MEMBER", Ids.enc(Ids.MEMBER, m.getId()), m.getDisplayName(), null);
        p.getMembers().remove(m);
        views.dropExt(MemberExt.class, m.getId());
        members.delete(m);
        members.flush();
        return J.obj("tasksReassigned", reassigned, "reassignedTo", reassignTo);
    }

    /** Passes everything under a temporary name, from an import, to someone in the project. It cannot be undone. */
    @PostMapping("/projects/{projectId}/members/{memberId}/assign")
    @RequireScope("members:write")
    public ResponseEntity<Object> assign(@PathVariable String projectId, @PathVariable String memberId, @RequestBody(required = false) JsonNode body,
                                         @RequestParam(defaultValue = "false") boolean dryRun) {
        Project p = access.writable(projectId, "PROJECT_VIEW");
        if (!p.getWorkGroup().isLeader(access.ctx().userId)) throw ApiException.forbidden("Only the working group leader can assign a temporary name");
        ProjectMember from = find(p, memberId);
        if (!from.isPlaceholder()) throw ApiException.conflict("Only a temporary name can be assigned to someone else");
        Long toId = new Patch(body).id("toMemberId", Ids.MEMBER);
        if (toId == null) throw ApiException.invalid("toMemberId", "required", "is required");
        ProjectMember to = access.memberInProject(p, toId, "toMemberId");
        if (toId.equals(from.getId())) throw ApiException.invalid("toMemberId", "same_member", "must be another member");
        String name = from.getDisplayName(), projectName = p.getName();
        Long userId = to.accountId();

        Map<String, Object> passedOn = temporaryNames.assign(p, from, to);
        activity.event("member.assigned").project(p.getWorkGroup().getId(), p.getId()).subject("MEMBER", Ids.enc(Ids.MEMBER, toId), to.getDisplayName())
                .data(J.obj("temporaryName", name, "temporaryMemberId", memberId, "passedOn", passedOn)).save();
        notifier.notify(userId, access.ctx().userId, "ASSIGNED", "What \"" + name + "\" had in " + projectName + " is now yours", null,
                p.getId(), "PROJECT", projectId);
        return DryRun.finish(dryRun, 200, J.obj("member", views.member(access.memberInProject(p, toId, null)), "passedOn", passedOn));
    }

    @PostMapping("/projects/{projectId}/leave")
    @RequireScope("members:write")
    public ResponseEntity<Void> leave(@PathVariable String projectId) {
        Project p = access.project(projectId, null);
        if (p.getWorkGroup().isLeader(access.ctx().userId)) throw ApiException.conflict("The working group leader cannot leave its projects");
        ProjectMember m = access.member(p);
        removeMember(p, m, null);
        log("member.left", p, "MEMBER", Ids.enc(Ids.MEMBER, m.getId()), m.getDisplayName(), null);
        return ResponseEntity.noContent().build();
    }

    // ---------- roles ----------

    @GetMapping("/projects/{projectId}/roles")
    @RequireScope("members:read")
    public Map<String, Object> listRoles(@PathVariable String projectId) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        return ListQuery.all(roles.list(p).stream().map(views::role).toList());
    }

    @PostMapping("/projects/{projectId}/roles")
    @RequireScope("members:write")
    public ResponseEntity<Object> createRole(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "ROLE_MANAGE");
        Patch b = new Patch(body);
        String name = b.requireStr("name");
        if (name.length() > 60) throw ApiException.invalid("name", "too_long", "must be at most 60 characters");
        if (roles.list(p).stream().anyMatch(r -> r.getName().equalsIgnoreCase(name))) throw ApiException.invalid("name", "duplicate", "a role with that name already exists");
        List<String> perms = b.strList("permissions");
        if (perms == null) throw ApiException.invalid("permissions", "required", "is required");
        Role r = new Role(name, p);
        roles.setPermissions(r, perms);
        roleRepo.save(r);
        p.getRoles().add(r);
        log("role.created", p, "ROLE", Ids.enc(Ids.ROLE, r.getId()), name, null);
        return ResponseEntity.status(201).body(views.role(r));
    }

    @PatchMapping("/projects/{projectId}/roles/{roleId}")
    @RequireScope("members:write")
    public Map<String, Object> updateRole(@PathVariable String projectId, @PathVariable String roleId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "ROLE_MANAGE");
        Role r = roles.find(p, roleId, null);
        Patch b = new Patch(body);
        Diff d = new Diff();
        boolean system = Perms.SYSTEM_ROLES.containsKey(r.getName());
        if (b.has("name")) {
            if (system) throw ApiException.conflict("Built-in roles cannot be renamed");
            String name = b.requireStr("name");
            d.put("name", r.getName(), name);
            r.setName(name);
        }
        if (b.has("permissions")) {
            if (r.getName().equals("Admin")) throw ApiException.conflict("The Admin role always has every permission");
            List<String> perms = Optional.ofNullable(b.strList("permissions")).orElse(List.of());
            d.put("permissions", r.getPermissions().stream().map(Permission::getCode).sorted().toList(), perms.stream().sorted().toList());
            roles.setPermissions(r, perms);
        }
        log("role.updated", p, "ROLE", roleId, r.getName(), d);
        return views.role(r);
    }

    @DeleteMapping("/projects/{projectId}/roles/{roleId}")
    @RequireScope("members:write")
    public ResponseEntity<Void> deleteRole(@PathVariable String projectId, @PathVariable String roleId, @RequestParam(required = false) String replaceWith) {
        Project p = access.writable(projectId, "ROLE_MANAGE");
        Role r = roles.find(p, roleId, null);
        if (Perms.SYSTEM_ROLES.containsKey(r.getName())) throw ApiException.conflict("Built-in roles cannot be deleted");
        Role replacement = replaceWith == null ? null : roles.find(p, replaceWith, "replaceWith");
        if (replacement != null && replacement.getId().equals(r.getId())) throw ApiException.invalid("replaceWith", "same_role", "must be another role");
        for (ProjectMember m : new ArrayList<>(r.getMembers())) {
            m.getRoles().remove(r);
            if (replacement != null) {
                m.getRoles().add(replacement);
                replacement.getMembers().add(m);
            }
        }
        log("role.deleted", p, "ROLE", roleId, r.getName(), null);
        roles.delete(r);
        return ResponseEntity.noContent().build();
    }
}
