package com.twinchainstudios.ourkanban.api.web;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.ActivityEntry;
import com.twinchainstudios.ourkanban.api.model.Comment;
import com.twinchainstudios.ourkanban.api.model.EventExt;
import com.twinchainstudios.ourkanban.api.repo.ActivityRepo;
import com.twinchainstudios.ourkanban.api.repo.CommentRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** The activity log (read side) and cross-project search. */
@RestController
@RequestMapping("/v1")
@Transactional(readOnly = true)
public class ActivityController {

    private final Access access;
    private final Views views;
    private final ActivityRepo repo;
    private final ActivityService activity;
    private final ProjectRepository projects;
    private final WorkGroupRepository groups;
    private final CommentRepo comments;

    public ActivityController(Access access, Views views, ActivityRepo repo, ActivityService activity,
                              ProjectRepository projects, WorkGroupRepository groups, CommentRepo comments) {
        this.access = access;
        this.views = views;
        this.repo = repo;
        this.activity = activity;
        this.projects = projects;
        this.groups = groups;
        this.comments = comments;
    }

    /** `task.*`, `task.moved,member.*` → predicate on the event name. */
    public static Predicate<String> eventMatcher(String patterns) {
        if (patterns == null || patterns.isBlank()) return e -> true;
        List<Pattern> ps = J.csv(patterns).stream()
                .map(p -> Pattern.compile(Pattern.quote(p).replace("*", "\\E.*\\Q"))).toList();
        return e -> ps.stream().anyMatch(p -> p.matcher(e).matches());
    }

    private static String cursor(long beforeId) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(("b:" + beforeId).getBytes(StandardCharsets.UTF_8));
    }

    private static Long beforeId(String cursor) {
        if (cursor == null || cursor.isBlank()) return null;
        try {
            String s = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (!s.startsWith("b:")) throw new IllegalArgumentException();
            return Long.parseLong(s.substring(2));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Invalid cursor");
        }
    }

    /**
     * Newest first, keyset-paginated. Filters the DB can't express (event patterns,
     * visibility) are applied while scanning, in chunks.
     */
    private Map<String, Object> page(HttpServletRequest req, Long projectId, Long workGroupId, Long userId,
                                     Predicate<ActivityEntry> visible, boolean includeIp) {
        ListQuery q = ListQuery.of(req);
        String sort = req.getParameter("sort");
        if (sort != null && !sort.equals("-occurredAt")) throw ApiException.badRequest("Activity is always sorted by -occurredAt (newest first)");
        Predicate<String> ev = eventMatcher(q.param("event"));
        Long actor = q.param("actorUserId") == null ? null : Ids.dec(Ids.USER, q.param("actorUserId"));
        Long key = q.param("apiKeyId") == null ? null : Ids.dec(Ids.KEY, q.param("apiKeyId"));
        String source = q.param("source") == null ? null : q.param("source").toUpperCase();
        String subject = q.param("subjectId");
        Instant from = q.param("from") == null ? null : Patch.parseInstant("from", q.param("from"));
        Instant to = q.param("to") == null ? null : Patch.parseInstant("to", q.param("to"));
        Long before = beforeId(req.getParameter("cursor"));
        Long effectiveUser = userId != null ? userId : actor;
        List<ActivityEntry> out = new ArrayList<>();
        boolean more = false;
        for (int round = 0; round < 20 && !more; round++) {
            List<ActivityEntry> chunk = repo.search(projectId, workGroupId, effectiveUser, subject, source, key, from, to, before, PageRequest.of(0, 500));
            if (chunk.isEmpty()) break;
            for (ActivityEntry a : chunk) {
                before = a.id;
                if (!ev.test(a.event) || !visible.test(a)) continue;
                if (out.size() == q.limit) { more = true; break; }
                out.add(a);
            }
            if (chunk.size() < 500) break;
        }
        List<Object> data = out.stream().map(a -> (Object) activity.toJson(a, includeIp)).toList();
        return J.obj("data", data, "nextCursor", more ? cursor(out.get(out.size() - 1).id) : null, "hasMore", more);
    }

    @GetMapping("/projects/{projectId}/activity")
    @RequireScope("activity:read")
    public Map<String, Object> project(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "ACTIVITY_VIEW");
        boolean leader = p.getWorkGroup().isLeader(access.ctx().userId);
        return page(req, p.getId(), null, null, a -> true, leader);
    }

    @GetMapping("/workgroups/{workGroupId}/activity")
    @RequireScope("activity:read")
    public Map<String, Object> workGroup(@PathVariable String workGroupId, HttpServletRequest req) {
        WorkGroup g = access.leaderGroup(workGroupId);
        ApiContext c = access.ctx();
        return page(req, null, g.getId(), null, a -> a.projectId == null || c.keyProjectIds == null || c.keyProjectIds.contains(a.projectId), true);
    }

    @GetMapping("/me/activity")
    @RequireScope("activity:read")
    public Map<String, Object> me(HttpServletRequest req) {
        return page(req, null, null, access.ctx().userId, a -> true, true);
    }

    @GetMapping("/activity/{activityId}")
    @RequireScope("activity:read")
    public Map<String, Object> get(@PathVariable String activityId) {
        ActivityEntry a = repo.findById(Ids.dec(Ids.ACTIVITY, activityId)).orElseThrow(() -> ApiException.notFound("Activity entry"));
        Long me = access.ctx().userId;
        boolean own = me.equals(a.userId);
        boolean leader = false;
        if (a.projectId != null) {
            Project p = projects.findById(a.projectId).orElse(null);
            if (p != null) {
                leader = p.getWorkGroup().isLeader(me);
                if (!own && !(access.canSee(p) && access.has(p, "ACTIVITY_VIEW"))) throw ApiException.notFound("Activity entry");
            } else if (!own) {
                WorkGroup g = a.workGroupId == null ? null : groups.findById(a.workGroupId).orElse(null);
                if (g == null || !g.isLeader(me)) throw ApiException.notFound("Activity entry");
                leader = true;
            }
        } else if (a.workGroupId != null && !own) {
            WorkGroup g = groups.findById(a.workGroupId).orElse(null);
            if (g == null || !g.hasMember(me)) throw ApiException.notFound("Activity entry");
            leader = g.isLeader(me);
        } else if (!own) {
            throw ApiException.notFound("Activity entry");
        }
        return activity.toJson(a, own || leader);
    }

    // ---------- search ----------

    private record Hit(String type, String id, String projectId, String title, String snippet, double score, Instant at) {}

    @GetMapping("/search")
    @RequireScope("read")
    public Map<String, Object> search(@RequestParam String q, HttpServletRequest req) {
        String term = q.trim().toLowerCase();
        if (term.length() < 2) throw ApiException.invalid("q", "too_short", "must be at least 2 characters");
        ListQuery lq = ListQuery.of(req);
        Set<String> types = lq.param("types") == null ? Set.of("workgroup", "project", "task", "comment", "event", "note")
                : J.csvSet(lq.param("types").toLowerCase());
        ApiContext c = access.ctx();
        Long onlyProject = lq.param("projectId") == null ? null : Ids.dec(Ids.PROJECT, lq.param("projectId"));
        Long onlyGroup = lq.param("workGroupId") == null ? null : Ids.dec(Ids.WORKGROUP, lq.param("workGroupId"));
        List<Hit> hits = new ArrayList<>();
        for (WorkGroup g : groups.findAll()) {
            if (!g.hasMember(c.userId) || onlyGroup != null && !onlyGroup.equals(g.getId())) continue;
            if (c.keyWorkGroupIds != null && !c.keyWorkGroupIds.contains(g.getId())) continue;
            if (types.contains("workgroup") && onlyProject == null && c.hasScope("workgroups:read")) {
                score(term, g.getName(), null).ifPresent(s -> hits.add(new Hit("workgroup", Ids.enc(Ids.WORKGROUP, g.getId()), null, g.getName(), null, s, null)));
            }
            for (Project p : g.getProjects()) {
                if (onlyProject != null && !onlyProject.equals(p.getId()) || !access.canSee(p)) continue;
                String pid = Ids.enc(Ids.PROJECT, p.getId());
                if (types.contains("project") && c.hasScope("projects:read")) {
                    String desc = views.ext(p).description;
                    score(term, p.getName(), desc).ifPresent(s -> hits.add(new Hit("project", pid, pid, p.getName(), snippet(desc, term), s, null)));
                }
                if (types.contains("task") && c.hasScope("tasks:read")) {
                    for (Task t : p.getTasks()) {
                        score(term, t.getTitle(), t.getDescription()).ifPresent(s -> hits.add(new Hit("task", Ids.enc(Ids.TASK, t.getId()), pid,
                                "#" + views.ext(t).number + " " + t.getTitle(), snippet(t.getDescription(), term), s, Views.updatedAt(t, views.ext(t)))));
                    }
                }
                if (types.contains("comment") && c.hasScope("tasks:read")) {
                    for (Comment cm : comments.findByProjectId(p.getId())) {
                        score(term, null, cm.body).ifPresent(s -> hits.add(new Hit("comment", Ids.enc(Ids.COMMENT, cm.id), pid,
                                "Comment on " + Ids.enc(Ids.TASK, cm.taskId), snippet(cm.body, term), s, cm.createdAt)));
                    }
                }
                if (types.contains("event") && c.hasScope("events:read")) {
                    for (Event e : p.getEvents()) {
                        EventExt x = views.ext(e);
                        String title = x.title != null ? x.title : e.getText();
                        score(term, title, x.description).ifPresent(s -> hits.add(new Hit("event", Ids.enc(Ids.EVENT, e.getId()), pid,
                                title, snippet(x.description, term), s, Views.utc(e.getDate()))));
                    }
                }
                if (types.contains("note") && c.hasScope("blackboard:read")) {
                    for (Blackboard board : p.getBlackboards()) for (BlackboardElement el : board.getElements()) {
                        score(term, null, el.getTextContent()).ifPresent(s -> hits.add(new Hit("note", Ids.enc(Ids.ELEMENT, el.getId()), pid,
                                "Note on " + board.getName(), snippet(el.getTextContent(), term), s, el.getCreatedAt())));
                    }
                }
            }
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        Map<String, Comparator<Hit>> sorts = Map.of(
                "score", Comparator.comparingDouble(Hit::score),
                "updatedAt", Comparator.comparing(Hit::at, Comparator.nullsFirst(Comparator.naturalOrder())));
        return lq.page(hits, sorts, h -> J.obj("type", h.type(), "id", h.id(), "projectId", h.projectId(),
                "title", h.title(), "snippet", h.snippet(), "score", Math.round(h.score() * 100) / 100.0));
    }

    /** Title matches weigh more than body matches; whole-word and prefix matches more than substrings. */
    private static Optional<Double> score(String term, String title, String body) {
        double s = 0;
        String t = title == null ? "" : title.toLowerCase();
        String b = body == null ? "" : body.toLowerCase();
        if (t.equals(term)) s += 10;
        else if (t.startsWith(term)) s += 6;
        else if (t.contains(term)) s += 4;
        if (b.contains(term)) s += 1 + Math.min(2, (b.length() - b.replace(term, "").length()) / (double) term.length() / 3);
        if (s == 0) {
            String[] words = term.split("\\s+");
            if (words.length > 1 && Arrays.stream(words).allMatch(w -> t.contains(w) || b.contains(w))) s = 0.5;
        }
        return s == 0 ? Optional.empty() : Optional.of(s);
    }

    private static String snippet(String text, String term) {
        if (text == null || text.isBlank()) return null;
        int i = text.toLowerCase().indexOf(term);
        if (i < 0) return text.length() > 160 ? text.substring(0, 157) + "..." : text;
        int start = Math.max(0, i - 60), end = Math.min(text.length(), i + term.length() + 100);
        return (start > 0 ? "..." : "") + text.substring(start, end) + (end < text.length() ? "..." : "");
    }
}
