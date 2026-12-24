package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.Announcement;
import com.twinchainstudios.ourkanban.api.model.UserNotification;
import com.twinchainstudios.ourkanban.api.repo.AnnouncementRepo;
import com.twinchainstudios.ourkanban.api.repo.NotificationRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.ProjectMember;
import com.twinchainstudios.ourkanban.model.domain.Role;
import com.twinchainstudios.ourkanban.service.auth.EmailService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/v1")
@Transactional
public class NotificationsController {

    private final Access access;
    private final Views views;
    private final NotificationRepo notifications;
    private final AnnouncementRepo announcements;
    private final RoleOps roles;
    private final Notifier notifier;
    private final EmailService email;
    private final ActivityService activity;

    public NotificationsController(Access access, Views views, NotificationRepo notifications, AnnouncementRepo announcements,
                                   RoleOps roles, Notifier notifier, EmailService email, ActivityService activity) {
        this.access = access;
        this.views = views;
        this.notifications = notifications;
        this.announcements = announcements;
        this.roles = roles;
        this.notifier = notifier;
        this.email = email;
        this.activity = activity;
    }

    // ---------- inbox ----------

    @GetMapping("/me/notifications")
    @RequireScope("notifications:read")
    public Map<String, Object> inbox(HttpServletRequest req) {
        ListQuery q = ListQuery.of(req);
        Boolean unread = q.bool("unread");
        String kind = q.param("kind");
        Long projectId = q.param("projectId") == null ? null : Ids.dec(Ids.PROJECT, q.param("projectId"));
        ApiContext c = access.ctx();
        List<UserNotification> list = notifications.findByUserIdOrderByIdDesc(c.userId).stream()
                .filter(n -> unread == null || unread == !n.isRead)
                .filter(n -> kind == null || kind.equalsIgnoreCase(n.kind))
                .filter(n -> projectId == null || projectId.equals(n.projectId))
                .filter(n -> n.projectId == null || c.keyProjectIds == null || c.keyProjectIds.contains(n.projectId))
                .toList();
        Map<String, Object> page = q.page(list, Map.of("createdAt", Comparator.comparing((UserNotification n) -> n.id)), views::notification);
        page.put("unreadCount", list.stream().filter(n -> !n.isRead).count());
        return page;
    }

    @PatchMapping("/me/notifications/{notificationId}")
    @RequireScope("notifications:write")
    public Map<String, Object> mark(@PathVariable String notificationId, @RequestBody(required = false) JsonNode body) {
        UserNotification n = notifications.findById(Ids.dec(Ids.NOTIFICATION, notificationId))
                .filter(x -> x.userId.equals(access.ctx().userId)).orElseThrow(() -> ApiException.notFound("Notification"));
        Boolean read = new Patch(body).bool("read");
        if (read == null) throw ApiException.invalid("read", "required", "is required");
        n.isRead = read;
        return views.notification(n);
    }

    @PostMapping("/me/notifications/mark-all-read")
    @RequireScope("notifications:write")
    public ResponseEntity<Void> markAll(@RequestBody(required = false) JsonNode body) {
        Patch b = new Patch(body);
        Long projectId = b.id("projectId", Ids.PROJECT);
        notifications.markAllRead(access.ctx().userId, projectId);
        return ResponseEntity.noContent().build();
    }

    // ---------- announcements ----------

    private Map<String, Object> view(Announcement a) {
        return J.obj(
                "id", Ids.enc(Ids.ANNOUNCEMENT, a.id),
                "projectId", Ids.enc(Ids.PROJECT, a.projectId),
                "authorId", Ids.enc(Ids.MEMBER, a.authorMemberId),
                "text", a.text,
                "roleIds", J.csv(a.roleIds),
                "memberIds", J.csv(a.memberIds),
                "channels", J.csv(a.channels),
                "createdAt", a.createdAt);
    }

    @GetMapping("/projects/{projectId}/announcements")
    @RequireScope("notifications:read")
    public Map<String, Object> list(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ProjectMember me = access.member(p);
        Set<String> myRoles = new HashSet<>();
        for (Role r : me.getRoles()) myRoles.add(Ids.enc(Ids.ROLE, r.getId()));
        boolean leader = p.getWorkGroup().isLeader(access.ctx().userId);
        String mine = Ids.enc(Ids.MEMBER, me.getId());
        List<Announcement> list = announcements.findByProjectIdOrderByIdDesc(p.getId()).stream().filter(a -> {
            if (leader || mine.equals(Ids.enc(Ids.MEMBER, a.authorMemberId))) return true;
            List<String> rs = J.csv(a.roleIds), ms = J.csv(a.memberIds);
            if (rs.isEmpty() && ms.isEmpty()) return true;
            return ms.contains(mine) || rs.stream().anyMatch(myRoles::contains);
        }).toList();
        return ListQuery.of(req).page(list, Map.of("createdAt", Comparator.comparing((Announcement a) -> a.id)), this::view);
    }

    @PostMapping("/projects/{projectId}/announcements")
    @RequireScope("notifications:write")
    public ResponseEntity<Object> create(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "ANNOUNCEMENT_CREATE");
        Patch b = new Patch(body);
        String text = b.requireStr("text");
        if (text.isBlank() || text.length() > 5000) throw ApiException.invalid("text", "length", "must be 1 to 5000 characters");
        List<String> roleIds = Optional.ofNullable(b.strList("roleIds")).orElse(List.of());
        List<Long> memberIds = Optional.ofNullable(b.ids("memberIds", Ids.MEMBER)).orElse(List.of());
        List<String> channels = Optional.ofNullable(b.strList("channels")).orElse(List.of("IN_APP")).stream().map(String::toUpperCase).distinct().toList();
        for (String ch : channels) if (!ch.equals("IN_APP") && !ch.equals("EMAIL")) throw ApiException.invalid("channels", "enum", "must be IN_APP or EMAIL");
        if (channels.isEmpty()) throw ApiException.invalid("channels", "empty", "must contain IN_APP and/or EMAIL");
        Set<Long> roleSet = new HashSet<>();
        for (String r : roleIds) roleSet.add(roles.find(p, r, "roleIds").getId());
        for (Long m : memberIds) access.memberInProject(p, m, "memberIds");

        ProjectMember author = access.member(p);
        Set<ProjectMember> recipients = new LinkedHashSet<>();
        for (ProjectMember m : p.getMembers()) {
            boolean all = roleSet.isEmpty() && memberIds.isEmpty();
            boolean byRole = m.getRoles().stream().anyMatch(r -> roleSet.contains(r.getId()));
            if (all || byRole || memberIds.contains(m.getId())) recipients.add(m);
        }
        recipients.removeIf(m -> m.isPlaceholder() || m.getId().equals(author.getId()));

        Announcement a = new Announcement();
        a.projectId = p.getId();
        a.authorMemberId = author.getId();
        a.text = text;
        a.roleIds = J.joinCsv(roleSet.stream().map(id -> Ids.enc(Ids.ROLE, id)).toList());
        a.memberIds = J.joinCsv(memberIds.stream().map(id -> Ids.enc(Ids.MEMBER, id)).toList());
        a.channels = String.join(",", channels);
        announcements.save(a);
        String title = "Announcement in " + p.getName() + " from " + author.getDisplayName();
        int emailed = 0;
        for (ProjectMember m : recipients) {
            if (channels.contains("IN_APP")) {
                notifier.notify(m.getUser().getId(), access.ctx().userId, "ANNOUNCEMENT", title, text, p.getId(), "ANNOUNCEMENT", Ids.enc(Ids.ANNOUNCEMENT, a.id));
            }
            if (channels.contains("EMAIL") && m.getUser().getEmail() != null) {
                email.sendPlain(m.getUser().getEmail(), "[OurKanban] " + title, text);
                emailed++;
            }
        }
        activity.event("announcement.created").project(p.getWorkGroup().getId(), p.getId())
                .subject("ANNOUNCEMENT", Ids.enc(Ids.ANNOUNCEMENT, a.id), text.length() > 60 ? text.substring(0, 57) + "..." : text)
                .data(J.obj("recipients", recipients.size(), "channels", channels)).save();
        Map<String, Object> out = view(a);
        out.put("recipientCount", recipients.size());
        out.put("emailCount", emailed);
        return ResponseEntity.status(201).body(out);
    }

    @DeleteMapping("/projects/{projectId}/announcements/{announcementId}")
    @RequireScope("notifications:write")
    public ResponseEntity<Void> delete(@PathVariable String projectId, @PathVariable String announcementId) {
        Project p = access.writable(projectId, "PROJECT_VIEW");
        Announcement a = announcements.findById(Ids.dec(Ids.ANNOUNCEMENT, announcementId)).filter(x -> x.projectId.equals(p.getId()))
                .orElseThrow(() -> ApiException.notFound("Announcement"));
        boolean own = access.member(p).getId().equals(a.authorMemberId);
        if (!own && !p.getWorkGroup().isLeader(access.ctx().userId)) access.require(p, "ANNOUNCEMENT_CREATE");
        activity.event("announcement.deleted").project(p.getWorkGroup().getId(), p.getId())
                .subject("ANNOUNCEMENT", announcementId, a.text.length() > 60 ? a.text.substring(0, 57) + "..." : a.text).save();
        announcements.delete(a);
        return ResponseEntity.noContent().build();
    }
}
