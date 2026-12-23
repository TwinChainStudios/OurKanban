package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.InvitationExt;
import com.twinchainstudios.ourkanban.api.model.WorkGroupExt;
import com.twinchainstudios.ourkanban.api.repo.InvitationExtRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.dto.domain.groups.CreateWorkGroupRequest;
import com.twinchainstudios.ourkanban.model.auth.JoinRequestStatus;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.auth.WorkGroupJoin;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.auth.WorkGroupJoinRequestRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import com.twinchainstudios.ourkanban.service.auth.user.WorkGroupJoinService;
import com.twinchainstudios.ourkanban.service.domain.WorkGroupService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/v1")
@Transactional
public class WorkGroupsController {

    private final Access access;
    private final Views views;
    private final WorkGroupRepository groups;
    private final WorkGroupService groupService;
    private final WorkGroupJoinService joinService;
    private final WorkGroupJoinRequestRepository joins;
    private final InvitationExtRepo invitationExt;
    private final UserRepository users;
    private final ActivityService activity;
    private final JobService jobs;
    private final Notifier notifier;
    private final LiveSync live;

    public WorkGroupsController(Access access, Views views, WorkGroupRepository groups, WorkGroupService groupService,
                                WorkGroupJoinService joinService, WorkGroupJoinRequestRepository joins,
                                InvitationExtRepo invitationExt, UserRepository users, ActivityService activity,
                                JobService jobs, Notifier notifier, LiveSync live) {
        this.live = live;
        this.access = access;
        this.views = views;
        this.groups = groups;
        this.groupService = groupService;
        this.joinService = joinService;
        this.joins = joins;
        this.invitationExt = invitationExt;
        this.users = users;
        this.activity = activity;
        this.jobs = jobs;
        this.notifier = notifier;
    }

    private String gid(WorkGroup g) { return Ids.enc(Ids.WORKGROUP, g.getId()); }

    @GetMapping("/workgroups")
    @RequireScope("workgroups:read")
    public Map<String, Object> list(HttpServletRequest req) {
        ListQuery q = ListQuery.of(req);
        ApiContext c = access.ctx();
        String role = q.param("role");
        List<WorkGroup> mine = groups.findByUsers_Id(c.userId).stream()
                .filter(g -> c.keyWorkGroupIds == null || c.keyWorkGroupIds.contains(g.getId()))
                .filter(g -> role == null || (role.equalsIgnoreCase("LEADER") == g.isLeader(c.userId)))
                .sorted(Comparator.comparing(WorkGroup::getId))
                .toList();
        return q.page(mine, Map.of("name", ListQuery.by(WorkGroup::getName), "createdAt", ListQuery.by(WorkGroup::getId)), views::workGroup);
    }

    @PostMapping("/workgroups")
    @RequireScope("workgroups:write")
    public ResponseEntity<Object> create(@RequestBody(required = false) JsonNode body) {
        Patch p = new Patch(body);
        String name = p.requireStr("name");
        if (name.length() > 100) throw ApiException.invalid("name", "too_long", "must be at most 100 characters");
        if (access.ctx().keyWorkGroupIds != null) throw ApiException.forbidden("This API key is restricted to existing working groups");
        Long id = groupService.createWorkGroup(new CreateWorkGroupRequest(name), access.ctx().username).id();
        WorkGroup g = groups.findById(id).orElseThrow();
        WorkGroupExt e = views.ext(g);
        e.description = p.str("description", 2000);
        activity.event("workgroup.created").workGroup(g.getId()).subject("WORKGROUP", gid(g), g.getName()).save();
        return ResponseEntity.status(201).body(views.workGroup(g));
    }

    @GetMapping("/workgroups/{workGroupId}")
    @RequireScope("workgroups:read")
    public Map<String, Object> get(@PathVariable String workGroupId) {
        return views.workGroup(access.group(workGroupId));
    }

    @PatchMapping("/workgroups/{workGroupId}")
    @RequireScope("workgroups:write")
    public Map<String, Object> update(@PathVariable String workGroupId, @RequestBody(required = false) JsonNode body) {
        WorkGroup g = access.leaderGroup(workGroupId);
        Patch p = new Patch(body);
        WorkGroupExt e = views.ext(g);
        Diff d = new Diff();
        if (p.has("name")) {
            String name = p.requireStr("name");
            if (name.length() > 100) throw ApiException.invalid("name", "too_long", "must be at most 100 characters");
            d.put("name", g.getName(), name);
            g.setName(name);
        }
        if (p.has("description")) {
            String desc = p.str("description", 2000);
            d.put("description", e.description, desc);
            e.description = desc;
        }
        e.updatedAt = Instant.now();
        activity.event("workgroup.updated").workGroup(g.getId()).subject("WORKGROUP", gid(g), g.getName()).changes(d).save();
        return views.workGroup(g);
    }

    @DeleteMapping("/workgroups/{workGroupId}")
    @RequireScope("admin")
    public ResponseEntity<Object> delete(@PathVariable String workGroupId, @RequestParam(defaultValue = "false") boolean dryRun) {
        WorkGroup g = access.leaderGroup(workGroupId);
        Long id = g.getId();
        String name = g.getName();
        int tasks = g.getProjects().stream().mapToInt(pr -> pr.getTasks().size()).sum();
        Map<String, Object> impact = J.obj("projects", g.getProjects().size(), "tasks", tasks, "members", g.getUsers().size());
        if (dryRun) return DryRun.finish(true, 200, J.obj("wouldDelete", impact));
        activity.event("workgroup.deleted").workGroup(id).subject("WORKGROUP", Ids.enc(Ids.WORKGROUP, id), name).data(impact).save();
        List<Long> members = g.getUsers().stream().map(User::getId).toList();
        var job = jobs.start("DELETE_WORKGROUP", (progress, j) -> {
            groups.findById(id).ifPresent(group -> {
                joins.findByWorkGroup(group).forEach(joins::delete);
                groups.delete(group);
                live.personalProjectsChanged(members);
            });
            return J.obj("workGroupId", Ids.enc(Ids.WORKGROUP, id), "deleted", impact);
        });
        return ResponseEntity.status(202).body(views.job(job));
    }

    @PostMapping("/workgroups/{workGroupId}/transfer")
    @RequireScope("admin")
    public Map<String, Object> transfer(@PathVariable String workGroupId, @RequestBody(required = false) JsonNode body) {
        WorkGroup g = access.leaderGroup(workGroupId);
        Long target = new Patch(body).id("userId", Ids.USER);
        if (target == null) throw ApiException.invalid("userId", "required", "is required");
        if (!g.hasMember(target)) throw ApiException.invalid("userId", "not_member", "must be a member of the working group");
        User previous = g.getLeader();
        User next = users.findById(target).orElseThrow();
        g.setLeader(next);
        activity.event("workgroup.transferred").workGroup(g.getId()).subject("WORKGROUP", gid(g), g.getName())
                .changes(new Diff().put("leaderId", Ids.enc(Ids.USER, previous.getId()), Ids.enc(Ids.USER, target))).save();
        notifier.notify(target, access.ctx().userId, "LEADERSHIP", "You are now the leader of " + g.getName(), null, null, "WORKGROUP", gid(g));
        return views.workGroup(g);
    }

    @GetMapping("/workgroups/{workGroupId}/members")
    @RequireScope("workgroups:read")
    public Map<String, Object> members(@PathVariable String workGroupId, HttpServletRequest req) {
        WorkGroup g = access.group(workGroupId);
        return ListQuery.of(req).page(new ArrayList<>(g.getUsers()),
                Map.of("username", ListQuery.by(User::getUsername)),
                u -> {
                    Map<String, Object> m = views.publicUser(u);
                    m.put("role", g.isLeader(u.getId()) ? "LEADER" : "MEMBER");
                    return m;
                });
    }

    @DeleteMapping("/workgroups/{workGroupId}/members/{userId}")
    @RequireScope("workgroups:write")
    public ResponseEntity<Object> removeMember(@PathVariable String workGroupId, @PathVariable String userId,
                                               @RequestParam(defaultValue = "false") boolean dryRun) {
        WorkGroup g = access.leaderGroup(workGroupId);
        Long uid = Ids.dec(Ids.USER, userId);
        if (!g.hasMember(uid)) throw ApiException.notFound("Member");
        groupService.removeMember(g.getId(), uid, access.ctx().username);
        activity.event("workgroup.member_removed").workGroup(g.getId()).subject("USER", userId, null).save();
        notifier.notify(uid, access.ctx().userId, "REMOVED", "You were removed from " + g.getName(), null, null, "WORKGROUP", gid(g));
        return DryRun.finish(dryRun, 204, null);
    }

    @PostMapping("/workgroups/{workGroupId}/leave")
    @RequireScope("workgroups:write")
    public ResponseEntity<Void> leave(@PathVariable String workGroupId) {
        WorkGroup g = access.group(workGroupId);
        if (g.isLeader(access.ctx().userId) && g.getUsers().size() > 1) {
            throw ApiException.conflict("Transfer the leadership with POST /workgroups/{id}/transfer before leaving");
        }
        activity.event("workgroup.member_left").workGroup(g.getId()).subject("USER", Ids.enc(Ids.USER, access.ctx().userId), access.ctx().username).save();
        groupService.leaveWorkGroup(g.getId(), access.ctx().username);
        return ResponseEntity.noContent().build();
    }

    // ---------- invitations ----------

    private Map<String, Object> inv(WorkGroupJoin j) {
        return views.invitation(j, invitationExt.findById(j.getId()).orElse(null));
    }

    @GetMapping("/workgroups/{workGroupId}/invitations")
    @RequireScope("workgroups:read")
    public Map<String, Object> invitations(@PathVariable String workGroupId, HttpServletRequest req) {
        WorkGroup g = access.leaderGroup(workGroupId);
        ListQuery q = ListQuery.of(req);
        String status = q.param("status");
        List<WorkGroupJoin> list = joins.findByWorkGroup(g).stream()
                .filter(j -> status == null || Views.invitationStatus(j, invitationExt.findById(j.getId()).orElse(null)).equalsIgnoreCase(status))
                .sorted(Comparator.comparing(WorkGroupJoin::getId).reversed())
                .toList();
        return q.page(list, Map.of("createdAt", ListQuery.by(WorkGroupJoin::getCreatedAt)), this::inv);
    }

    @PostMapping("/workgroups/{workGroupId}/invitations")
    @RequireScope("workgroups:write")
    public ResponseEntity<Object> invite(@PathVariable String workGroupId, @RequestBody(required = false) JsonNode body) {
        WorkGroup g = access.leaderGroup(workGroupId);
        Patch p = new Patch(body);
        List<String> invitees = p.strList("invitees");
        if (invitees == null || invitees.isEmpty()) throw ApiException.invalid("invitees", "required", "must list at least one user");
        if (invitees.size() > 50) throw ApiException.invalid("invitees", "too_many", "can list at most 50 users");
        String message = p.str("message", 2000);
        List<Long> projectIds = p.ids("projectIds", Ids.PROJECT);
        if (projectIds != null) {
            for (Long pid : projectIds) {
                if (g.getProjects().stream().noneMatch(pr -> pr.getId().equals(pid))) throw ApiException.invalid("projectIds", "not_in_group", "must be projects of this working group");
            }
        }
        List<Object> created = new ArrayList<>();
        for (String raw : invitees) {
            User u = resolveUser(raw);
            try {
                joinService.sendJoinRequest(g.getId(), u.getUsername(), access.ctx().username);
            } catch (com.twinchainstudios.ourkanban.exception.ConflictException e) {
                throw ApiException.invalid("invitees", "conflict", raw + ": " + e.getMessage());
            }
            WorkGroupJoin j = joins.findByUserAndWorkGroup(u, g).orElseThrow();
            InvitationExt e = invitationExt.findById(j.getId()).orElseGet(() -> {
                InvitationExt x = new InvitationExt();
                x.join = j;
                return x;
            });
            e.message = message;
            e.projectIds = projectIds == null ? null : J.joinCsv(projectIds);
            e.expiresAt = Instant.now().plus(Duration.ofDays(30));
            invitationExt.save(e);
            String invId = Ids.enc(Ids.INVITATION, j.getId());
            activity.event("invitation.created").workGroup(g.getId()).subject("INVITATION", invId, u.getUsername()).save();
            notifier.notify(u.getId(), access.ctx().userId, "INVITATION", access.ctx().username + " invited you to " + g.getName(), message, null, "INVITATION", invId);
            created.add(inv(j));
        }
        return ResponseEntity.status(201).body(ListQuery.all(created));
    }

    private User resolveUser(String raw) {
        Long id = Ids.tryDec(Ids.USER, raw);
        Optional<User> u = id != null ? users.findById(id) : raw.contains("@") ? users.findByEmail(raw) : users.findByUsername(raw);
        return u.filter(x -> !x.isDeleted()).orElseThrow(() -> ApiException.invalid("invitees", "unknown_user", "no user matches " + raw));
    }

    @DeleteMapping("/workgroups/{workGroupId}/invitations/{invitationId}")
    @RequireScope("workgroups:write")
    public ResponseEntity<Void> revoke(@PathVariable String workGroupId, @PathVariable String invitationId) {
        WorkGroup g = access.leaderGroup(workGroupId);
        WorkGroupJoin j = joins.findById(Ids.dec(Ids.INVITATION, invitationId))
                .filter(x -> x.getWorkGroup().getId().equals(g.getId())).orElseThrow(() -> ApiException.notFound("Invitation"));
        if (j.getStatus() != JoinRequestStatus.PENDING) throw ApiException.conflict("Only pending invitations can be revoked");
        joinService.cancelJoinRequest(g.getId(), j.getUser().getUsername(), access.ctx().username);
        activity.event("invitation.revoked").workGroup(g.getId()).subject("INVITATION", invitationId, j.getUser().getUsername()).save();
        return ResponseEntity.noContent().build();
    }

    private WorkGroupJoin myPending(String invitationId) {
        WorkGroupJoin j = joins.findById(Ids.dec(Ids.INVITATION, invitationId))
                .filter(x -> x.getUser().getId().equals(access.ctx().userId)).orElseThrow(() -> ApiException.notFound("Invitation"));
        String status = Views.invitationStatus(j, invitationExt.findById(j.getId()).orElse(null));
        if (!status.equals("PENDING")) throw ApiException.conflict("This invitation is " + status.toLowerCase());
        return j;
    }

    @GetMapping("/me/invitations")
    @RequireScope("workgroups:read")
    public Map<String, Object> myInvitations(HttpServletRequest req) {
        ListQuery q = ListQuery.of(req);
        User me = access.me();
        String status = Optional.ofNullable(q.param("status")).orElse("PENDING");
        List<WorkGroupJoin> list = joins.findAll().stream()
                .filter(j -> j.getUser().getId().equals(me.getId()))
                .filter(j -> status.equalsIgnoreCase("ALL") || Views.invitationStatus(j, invitationExt.findById(j.getId()).orElse(null)).equalsIgnoreCase(status))
                .sorted(Comparator.comparing(WorkGroupJoin::getId).reversed()).toList();
        return q.page(list, Map.of("createdAt", ListQuery.by(WorkGroupJoin::getCreatedAt)), this::inv);
    }

    @PostMapping("/me/invitations/{invitationId}/accept")
    @RequireScope("workgroups:write")
    public Map<String, Object> accept(@PathVariable String invitationId) {
        WorkGroupJoin j = myPending(invitationId);
        WorkGroup g = j.getWorkGroup();
        joinService.resolveJoinRequest(g.getId(), access.ctx().username, true);
        activity.event("invitation.accepted").workGroup(g.getId()).subject("INVITATION", invitationId, access.ctx().username).save();
        activity.event("workgroup.member_joined").workGroup(g.getId()).subject("USER", Ids.enc(Ids.USER, access.ctx().userId), access.ctx().username).save();
        if (j.getInvitedBy() != null) {
            notifier.notify(j.getInvitedBy().getId(), access.ctx().userId, "INVITATION", access.ctx().username + " joined " + g.getName(), null, null, "WORKGROUP", gid(g));
        }
        return views.workGroup(groups.findById(g.getId()).orElseThrow());
    }

    @PostMapping("/me/invitations/{invitationId}/decline")
    @RequireScope("workgroups:write")
    public ResponseEntity<Void> decline(@PathVariable String invitationId) {
        WorkGroupJoin j = myPending(invitationId);
        joinService.resolveJoinRequest(j.getWorkGroup().getId(), access.ctx().username, false);
        activity.event("invitation.declined").workGroup(j.getWorkGroup().getId()).subject("INVITATION", invitationId, access.ctx().username).save();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/workgroups/{workGroupId}/projects")
    @RequireScope("projects:read")
    public Map<String, Object> projects(@PathVariable String workGroupId, HttpServletRequest req) {
        WorkGroup g = access.group(workGroupId);
        ListQuery q = ListQuery.of(req);
        Boolean archived = q.bool("archived");
        List<Project> list = g.getProjects().stream().filter(access::canSee)
                .filter(p -> archived == null || views.ext(p).archived == archived)
                .sorted(Comparator.comparing(Project::getId)).toList();
        return q.page(list, Map.of("name", ListQuery.by(Project::getName), "createdAt", ListQuery.by(Project::getId)), views::project);
    }
}
