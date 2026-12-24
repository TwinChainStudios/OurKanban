package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.StoredFile;
import com.twinchainstudios.ourkanban.api.model.UserPreferences;
import com.twinchainstudios.ourkanban.api.repo.UserPreferencesRepo;
import com.twinchainstudios.ourkanban.api.repo.UserSessionRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.dto.auth.request.UpdatePasswordRequest;
import com.twinchainstudios.ourkanban.dto.auth.request.UpdateUsernameRequest;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.Task;
import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import com.twinchainstudios.ourkanban.service.auth.user.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@RestController
@RequestMapping("/v1")
@Transactional
public class MeController {

    private final Access access;
    private final Views views;
    private final UserPreferencesRepo prefsRepo;
    private final UserSessionRepo sessions;
    private final UserRepository users;
    private final WorkGroupRepository groups;
    private final ProjectMemberRepository members;
    private final AuthService auth;
    private final ActivityService activity;
    private final JobService jobs;
    private final FileStore fileStore;

    public MeController(Access access, Views views, UserPreferencesRepo prefsRepo, UserSessionRepo sessions,
                        UserRepository users, WorkGroupRepository groups, ProjectMemberRepository members,
                        AuthService auth, ActivityService activity, JobService jobs, FileStore fileStore) {
        this.fileStore = fileStore;
        this.access = access;
        this.views = views;
        this.prefsRepo = prefsRepo;
        this.sessions = sessions;
        this.users = users;
        this.groups = groups;
        this.members = members;
        this.auth = auth;
        this.activity = activity;
        this.jobs = jobs;
    }

    private UserPreferences prefs(Long userId) {
        return prefsRepo.findById(userId).orElseGet(() -> {
            UserPreferences p = new UserPreferences();
            p.userId = userId;
            return prefsRepo.save(p);
        });
    }

    @GetMapping("/me")
    @RequireScope("profile:read")
    public Map<String, Object> me() {
        User u = access.me();
        return views.me(u, prefsRepo.findById(u.getId()).orElse(null));
    }

    @PatchMapping("/me")
    @RequireScope("profile:write")
    public Map<String, Object> updateMe(@RequestBody(required = false) JsonNode body) {
        Patch p = new Patch(body);
        User u = access.me();
        UserPreferences prefs = prefs(u.getId());
        Diff d = new Diff();
        if (p.has("username")) {
            String name = p.requireStr("username");
            if (!name.matches("[A-Za-z0-9._-]{3,30}")) {
                throw ApiException.invalid("username", "format", "must be 3-30 letters, digits, dots, dashes or underscores");
            }
            d.put("username", u.getUsername(), name);
            auth.updateUsername(u.getUsername(), new UpdateUsernameRequest(name));
        }
        if (p.has("locale")) {
            String locale = p.str("locale", 35);
            if (locale != null && !locale.matches("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*")) throw ApiException.invalid("locale", "format", "must be a BCP 47 language tag");
            d.put("locale", prefs.locale, locale);
            prefs.locale = locale;
        }
        if (p.has("timeZone")) {
            String tz = p.str("timeZone", 64);
            if (tz != null) {
                try {
                    ZoneId.of(tz);
                } catch (Exception e) {
                    throw ApiException.invalid("timeZone", "format", "must be an IANA time zone such as Europe/Madrid");
                }
            }
            d.put("timeZone", prefs.timeZone, tz);
            prefs.timeZone = tz;
        }
        prefs.updatedAt = Instant.now();
        activity.event("user.updated").subject("USER", Ids.enc(Ids.USER, u.getId()), u.getUsername()).changes(d).save();
        return views.me(users.findById(u.getId()).orElseThrow(), prefs);
    }

    @PostMapping("/me/password")
    @RequireScope("profile:write")
    public ResponseEntity<Void> password(@RequestBody(required = false) JsonNode body) {
        Patch p = new Patch(body);
        String next = p.requireStr("newPassword");
        if (next.length() < 8 || next.length() > 128) throw ApiException.invalid("newPassword", "length", "must be 8-128 characters");
        User u = access.me();
        try {
            auth.updatePassword(u.getUsername(), new UpdatePasswordRequest(p.str("currentPassword"), next));
        } catch (com.twinchainstudios.ourkanban.exception.ConflictException e) {
            throw ApiException.invalid("currentPassword", "incorrect", "is incorrect");
        }
        activity.event("user.updated").subject("USER", Ids.enc(Ids.USER, u.getId()), u.getUsername())
                .data(J.obj("passwordChanged", true)).save();
        return ResponseEntity.noContent().build();
    }

    @PutMapping(value = "/me/avatar", consumes = "multipart/form-data")
    @RequireScope("profile:write")
    public Map<String, Object> uploadAvatar(@RequestParam("file") MultipartFile file) {
        if (file.getSize() > 2 * 1024 * 1024) throw new ApiException(413, "payload_too_large", "Avatars can be at most 2 MB");
        User u = access.me();
        auth.updateProfilePicture(u.getUsername(), file);
        activity.event("user.updated").subject("USER", Ids.enc(Ids.USER, u.getId()), u.getUsername()).data(J.obj("avatar", "uploaded")).save();
        return me();
    }

    /** The same with a file already uploaded, for callers that can't send a form. */
    @PutMapping(value = "/me/avatar", consumes = "application/json")
    @RequireScope("profile:write")
    public Map<String, Object> chooseAvatar(@RequestBody(required = false) JsonNode body) {
        StoredFile f = access.file(new Patch(body).requireStr("fileId"));
        if (f.size > 2 * 1024 * 1024) throw new ApiException(413, "payload_too_large", "Avatars can be at most 2 MB");
        return uploadAvatar(new BytesMultipartFile(fileStore.read(f), f.name, f.mimeType));
    }

    @DeleteMapping("/me/avatar")
    @RequireScope("profile:write")
    public ResponseEntity<Void> deleteAvatar() {
        User u = access.me();
        auth.removeProfilePicture(u.getUsername());
        activity.event("user.updated").subject("USER", Ids.enc(Ids.USER, u.getId()), u.getUsername()).data(J.obj("avatar", "removed")).save();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me/preferences")
    @RequireScope("profile:read")
    @SuppressWarnings("unchecked")
    public Map<String, Object> preferences() {
        Map<String, Object> out = J.obj("theme", "system", "emailDigest", "WEEKLY",
                "notifications", J.obj("MENTION", List.of("IN_APP", "EMAIL"), "ASSIGNED", List.of("IN_APP"),
                        "DUE_SOON", List.of("IN_APP"), "INVITATION", List.of("IN_APP", "EMAIL"),
                        "ANNOUNCEMENT", List.of("IN_APP"), "COMMENT", List.of("IN_APP")));
        Object stored = views.readJson(prefs(access.ctx().userId).preferences);
        if (stored instanceof Map<?, ?> m) out.putAll((Map<String, Object>) m);
        return out;
    }

    @PatchMapping("/me/preferences")
    @RequireScope("profile:write")
    @SuppressWarnings("unchecked")
    public Map<String, Object> updatePreferences(@RequestBody(required = false) JsonNode body) {
        Patch p = new Patch(body);
        String theme = p.oneOf("theme", "LIGHT", "DARK", "SYSTEM");
        String digest = p.oneOf("emailDigest", "NONE", "DAILY", "WEEKLY");
        UserPreferences prefs = prefs(access.ctx().userId);
        Map<String, Object> stored = views.readJson(prefs.preferences) instanceof Map<?, ?> m ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
        if (theme != null) stored.put("theme", theme.toLowerCase());
        if (p.isNull("theme")) stored.remove("theme");
        if (digest != null) stored.put("emailDigest", digest);
        if (p.isNull("emailDigest")) stored.remove("emailDigest");
        if (p.has("notifications")) {
            Patch n = p.obj("notifications");
            Map<String, Object> current = stored.get("notifications") instanceof Map<?, ?> cm ? new LinkedHashMap<>((Map<String, Object>) cm) : new LinkedHashMap<>();
            if (n == null) {
                current.clear();
            } else {
                n.raw().fieldNames().forEachRemaining(kind -> {
                    List<String> channels = n.strList(kind);
                    if (channels == null) {
                        current.remove(kind);
                        return;
                    }
                    for (String c : channels) {
                        if (!c.equals("IN_APP") && !c.equals("EMAIL")) throw ApiException.invalid("notifications." + kind, "enum", "channels must be IN_APP or EMAIL");
                    }
                    current.put(kind, channels);
                });
            }
            stored.put("notifications", current);
        }
        prefs.preferences = views.writeJson(stored);
        prefs.updatedAt = Instant.now();
        return preferences();
    }

    @GetMapping("/me/tasks")
    @RequireScope("tasks:read")
    public Map<String, Object> myTasks(HttpServletRequest req) {
        ListQuery q = ListQuery.of(req);
        String status = Optional.ofNullable(q.param("status")).orElse("OPEN").toUpperCase();
        LocalDate dueBefore = q.param("dueBefore") == null ? null : LocalDate.parse(q.param("dueBefore"));
        Long onlyProject = q.param("projectId") == null ? null : Ids.dec(Ids.PROJECT, q.param("projectId"));
        List<Task> mine = new ArrayList<>();
        Map<Long, Set<Long>> done = new HashMap<>();
        for (var m : members.findAll()) {
            if (!m.belongsTo(access.ctx().userId)) continue;
            Project p = m.getProject();
            if (!access.canSee(p) || (onlyProject != null && !onlyProject.equals(p.getId()))) continue;
            Set<Long> doneCols = done.computeIfAbsent(p.getId(), k -> views.doneColumnIds(p));
            for (Task t : p.getTasks()) {
                if (t.getAssignee() == null || !t.getAssignee().getId().equals(m.getId())) continue;
                boolean isDone = t.getColumn() != null && doneCols.contains(t.getColumn().getId());
                if (status.equals("OPEN") && isDone || status.equals("DONE") && !isDone) continue;
                if (dueBefore != null && (t.getEndDate() == null || !t.getEndDate().isBefore(dueBefore))) continue;
                mine.add(t);
            }
        }
        Map<Long, Map<String, Object>> mapped = new HashMap<>();
        List<Map<String, Object>> all = views.tasks(mine, q.expand);
        for (int i = 0; i < mine.size(); i++) mapped.put(mine.get(i).getId(), all.get(i));
        return q.page(mine, Map.of("endDate", ListQuery.by(Task::getEndDate), "priority", ListQuery.by(t -> t.getPriority() == null ? 1 : t.getPriority().ordinal()),
                "title", ListQuery.by(Task::getTitle)), t -> mapped.get(t.getId()));
    }

    @GetMapping("/me/sessions")
    @RequireScope("profile:read")
    public Map<String, Object> sessions(HttpServletRequest req) {
        return ListQuery.of(req).page(sessions.findByUserIdOrderByLastSeenAtDesc(access.ctx().userId),
                Map.of("lastSeenAt", ListQuery.by(s -> s.lastSeenAt)),
                s -> J.obj("id", Ids.enc(Ids.SESSION, s.id), "firstSeenAt", s.firstSeenAt, "lastSeenAt", s.lastSeenAt,
                        "ip", s.ip, "userAgent", s.userAgent));
    }

    @PostMapping("/me/sessions/revoke-all")
    @RequireScope("profile:write")
    public ResponseEntity<Void> revokeAll() {
        User u = access.me();
        u.incrementTokenVersion();
        users.save(u);
        sessions.deleteByUser(u.getId());
        activity.event("user.updated").subject("USER", Ids.enc(Ids.USER, u.getId()), u.getUsername()).data(J.obj("sessionsRevoked", true)).save();
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me")
    @RequireScope("admin")
    public ResponseEntity<Object> deleteMe() {
        User u = access.me();
        for (WorkGroup g : groups.findByUsers_Id(u.getId())) {
            if (g.isLeader(u.getId()) && g.getUsers().size() > 1) {
                throw new ApiException(409, "conflict", "Transfer the leadership of \"" + g.getName() + "\" before deleting your account");
            }
        }
        UserPreferences prefs = prefs(u.getId());
        prefs.deletionScheduledAt = Instant.now().plus(Duration.ofDays(7));
        Long userId = u.getId();
        var job = jobs.start("DELETE_ACCOUNT", (progress, j) ->
                J.obj("userId", Ids.enc(Ids.USER, userId), "deletionScheduledAt", prefs.deletionScheduledAt,
                        "note", "The account is deleted after the grace period. Cancel with POST /me/cancel-deletion."));
        return ResponseEntity.status(202).body(views.job(job));
    }

    @PostMapping("/me/cancel-deletion")
    @RequireScope("admin")
    public Map<String, Object> cancelDeletion() {
        prefs(access.ctx().userId).deletionScheduledAt = null;
        return me();
    }

    @GetMapping("/users/{userId}")
    @RequireScope("profile:read")
    public Map<String, Object> user(@PathVariable String userId) {
        Long id = Ids.dec(Ids.USER, userId);
        User u = users.findById(id).filter(x -> !x.isDeleted()).orElseThrow(() -> ApiException.notFound("User"));
        Long me = access.ctx().userId;
        boolean shared = id.equals(me) || groups.findByUsers_Id(me).stream().anyMatch(g -> g.hasMember(id));
        if (!shared) throw ApiException.notFound("User");
        return views.publicUser(u);
    }

    @GetMapping("/users")
    @RequireScope("workgroups:read")
    public Map<String, Object> searchUsers(HttpServletRequest req) {
        ListQuery q = ListQuery.of(req);
        String term = q.param("q");
        if (term == null || term.length() < 2) throw ApiException.badRequest("q must be at least 2 characters");
        String lower = term.toLowerCase();
        List<User> found = users.findAll().stream()
                .filter(u -> !u.isDeleted())
                .filter(u -> u.getUsername().toLowerCase().contains(lower) || (u.getEmail() != null && u.getEmail().equalsIgnoreCase(term)))
                .limit(200)
                .toList();
        return q.page(found, Map.of("username", ListQuery.by(User::getUsername)), views::publicUser);
    }
}
