package com.twinchainstudios.ourkanban.api.transfer;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.repository.domain.EventRepository;
import com.twinchainstudios.ourkanban.service.domain.BlackboardImageStorageService;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Writes a whole project as one JSON file that {@link ProjectImporter} can read back, on this
 * server or another. Everything refers to everything else by the ids it has in the file. Files
 * (images, PDFs, attachments) go last, in base64, so neither side has to hold them in memory.
 *
 * Emails, permissions of people, API keys, webhooks and the trash are never written.
 */
@Service
public class ProjectExporter {

    /** Base64 takes a third more, and the result has to fit in {@link FileStore#MAX_PROJECT_BYTES}. */
    private static final long MAX_EMBEDDED_BYTES = 68L * 1024 * 1024;

    private final ObjectMapper mapper;
    private final Views views;
    private final ProjectOps ops;
    private final ActivityService activity;
    private final FileStore fileStore;
    private final BlackboardOps blackboards;
    private final BlackboardImageStorageService blackboardFiles;
    private final DashboardColumnRepository columns;
    private final EventRepository events;
    private final LabelRepo labels;
    private final ChecklistRepo checklist;
    private final CommentRepo comments;
    private final CommentReactionRepo reactions;
    private final AttachmentRepo attachments;
    private final WatcherRepo watchers;
    private final AnnouncementRepo announcements;
    private final StoredFileRepo files;
    private final ActivityRepo activityRepo;
    private final ThemeOps themes;

    public ProjectExporter(ObjectMapper mapper, Views views, ProjectOps ops, ActivityService activity, FileStore fileStore,
                           BlackboardOps blackboards, BlackboardImageStorageService blackboardFiles,
                           DashboardColumnRepository columns, EventRepository events, LabelRepo labels, ChecklistRepo checklist,
                           CommentRepo comments, CommentReactionRepo reactions, AttachmentRepo attachments,
                           WatcherRepo watchers, AnnouncementRepo announcements, StoredFileRepo files, ActivityRepo activityRepo,
                           ThemeOps themes) {
        this.mapper = mapper;
        this.views = views;
        this.ops = ops;
        this.activity = activity;
        this.fileStore = fileStore;
        this.blackboards = blackboards;
        this.blackboardFiles = blackboardFiles;
        this.columns = columns;
        this.events = events;
        this.labels = labels;
        this.checklist = checklist;
        this.comments = comments;
        this.reactions = reactions;
        this.attachments = attachments;
        this.watchers = watchers;
        this.announcements = announcements;
        this.files = files;
        this.activityRepo = activityRepo;
        this.themes = themes;
    }

    /** What was written, and the names of the files that did not fit or are gone from the disk. */
    public record Result(Map<String, Object> counts, List<String> omittedFiles) {}

    private interface Source {
        InputStream open() throws IOException;
    }

    private record Attached(String id, String name, String mimeType, Source source, long size) {}

    /** The files the exported objects mention, by their id in the export. */
    private static final class Attachments {
        final Map<String, Attached> found = new LinkedHashMap<>();
        final List<String> omitted = new ArrayList<>();
        private long total = 0;

        /** Returns the id to refer to the file by, or null if it is left out. */
        String add(String id, String name, String mimeType, Path path) {
            if (found.containsKey(id)) return id;
            try {
                return add(id, name, mimeType, () -> Files.newInputStream(path), Files.size(path));
            } catch (IOException e) {
                omitted.add(name);
                return null;
            }
        }

        String add(String id, String name, String mimeType, Source source, long size) {
            if (total + size > MAX_EMBEDDED_BYTES) {
                omitted.add(name);
                return null;
            }
            total += size;
            found.put(id, new Attached(id, name, mimeType, source, size));
            return id;
        }
    }

    /**
     * @param include sections to write ({@code tasks, events, blackboard, files, announcements,
     *                themes, activity}); empty means all of them except the activity log
     */
    public Result write(Project p, Set<String> include, OutputStream out) throws IOException {
        Attachments attached = new Attachments();
        Map<String, Object> data = data(p, include, attached);
        JsonGenerator g = mapper.getFactory().createGenerator(out);
        g.setCodec(mapper);
        g.writeStartObject();
        for (Map.Entry<String, Object> e : data.entrySet()) g.writeObjectField(e.getKey(), e.getValue());
        g.writeArrayFieldStart("files");
        for (Attached f : attached.found.values()) {
            g.writeStartObject();
            g.writeStringField("id", f.id());
            g.writeStringField("name", f.name());
            g.writeStringField("mimeType", f.mimeType());
            g.writeNumberField("size", f.size());
            g.writeFieldName("data");
            try (InputStream in = f.source().open()) {
                g.writeBinary(in, (int) f.size());
            }
            g.writeEndObject();
        }
        g.writeEndArray();
        g.writeEndObject();
        g.flush();

        Map<String, Object> counts = new LinkedHashMap<>();
        for (String section : List.of("columns", "labels", "drawers", "tasks", "events", "blackboards", "themes")) {
            if (data.get(section) instanceof List<?> l) counts.put(section, l.size());
        }
        counts.put("files", attached.found.size());
        return new Result(counts, attached.omitted);
    }

    private Map<String, Object> data(Project p, Set<String> include, Attachments attached) {
        boolean all = include.isEmpty();
        boolean withFiles = all || include.contains("files");
        Map<String, Object> out = J.obj("format", ProjectFile.FORMAT, "exportedAt", Instant.now());
        Map<String, Object> project = views.project(p);
        project.put("structure", ops.structure(p));
        out.put("project", project);
        Set<Long> done = views.doneColumnIds(p);
        out.put("columns", columns.findByProjectIdOrderByPositionAscIdAsc(p.getId()).stream().map(c -> views.column(c, done)).toList());
        out.put("drawers", views.drawers(p));
        out.put("labels", labels.findByProjectIdOrderByName(p.getId()).stream().map(views::label).toList());
        out.put("members", p.getMembers().stream().map(ProjectExporter::person).toList());
        if (all || include.contains("tasks")) out.put("tasks", tasks(p, withFiles, attached));
        if (all || include.contains("events")) {
            out.put("events", events.findByProjectId(p.getId()).stream().map(e -> {
                Map<String, Object> m = views.event(e);
                m.put("rsvps", views.rsvps(e));
                return m;
            }).toList());
        }
        if (all || include.contains("blackboard")) out.put("blackboards", blackboards(p, withFiles, attached));
        if (all || include.contains("announcements")) {
            // Those sent to some people only stay out: whoever exports may not be one of them.
            out.put("announcements", announcements.findByProjectIdOrderByIdDesc(p.getId()).stream()
                    .filter(a -> a.roleIds == null && a.memberIds == null)
                    .map(a -> J.obj("authorId", Ids.enc(Ids.MEMBER, a.authorMemberId), "text", a.text, "createdAt", a.createdAt)).toList());
        }
        if (all || include.contains("themes")) out.put("themes", themes(p, attached));
        if (include.contains("activity")) {
            out.put("activity", activityRepo.search(p.getId(), null, null, null, null, null, null, null, null,
                    PageRequest.of(0, 10000)).stream().map(a -> activity.toJson(a, false)).toList());
        }
        return out;
    }

    private static Map<String, Object> person(ProjectMember m) {
        return J.obj(
                "id", Ids.enc(Ids.MEMBER, m.getId()),
                "displayName", m.getDisplayName(),
                "username", m.isPlaceholder() ? null : m.getName(),
                "placeholder", m.isPlaceholder(),
                "roles", m.getRoles().stream().map(Role::getName).sorted().toList());
    }

    private List<Map<String, Object>> tasks(Project p, boolean withFiles, Attachments attached) {
        Map<Long, String> memberOfUser = p.getMembers().stream().filter(m -> !m.isPlaceholder())
                .collect(Collectors.toMap(ProjectMember::accountId, m -> Ids.enc(Ids.MEMBER, m.getId()), (a, b) -> a));
        Function<Long, String> member = userId -> userId == null ? null : memberOfUser.get(userId);
        List<Task> all = p.getTasks().stream().sorted(Comparator.comparing(Task::getId)).toList();
        List<Map<String, Object>> mapped = views.tasks(all, Set.of());
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Long id = all.get(i).getId();
            Map<String, Object> m = new LinkedHashMap<>(mapped.get(i));
            m.put("checklistItems", checklist.findByTaskIdOrderByPositionAscIdAsc(id).stream().map(views::checklistItem).toList());
            List<Comment> thread = comments.findByTaskIdOrderByIdAsc(id);
            List<CommentReaction> given = thread.isEmpty() ? List.of() : reactions.findByCommentIdIn(thread.stream().map(c -> c.id).toList());
            m.put("comments", thread.stream().map(c -> views.comment(c, given)).toList());
            m.put("watcherIds", watchers.findByTaskId(id).stream().map(w -> member.apply(w.userId)).filter(Objects::nonNull).toList());
            List<Map<String, Object>> links = new ArrayList<>();
            for (TaskAttachment a : attachments.findByTaskId(id)) {
                Map<String, Object> link = J.obj("url", a.url, "addedById",
                        a.addedByMemberId != null ? Ids.enc(Ids.MEMBER, a.addedByMemberId) : member.apply(a.addedByUserId), "createdAt", a.createdAt);
                if (a.fileId != null) {
                    StoredFile f = withFiles ? files.findById(a.fileId).orElse(null) : null;
                    String fileId = f == null ? null : attached.add(Ids.enc(Ids.FILE, f.id), f.name, f.mimeType, fileStore.path(f));
                    if (fileId == null) continue;
                    link.put("fileId", fileId);
                }
                links.add(link);
            }
            m.put("attachments", links);
            out.add(m);
        }
        return out;
    }

    /** Newest first, as they are listed. When not all of them fit, the active one goes before the others. */
    private List<Map<String, Object>> themes(Project p, Attachments attached) {
        ProjectTheme active = themes.active(p);
        if (active != null) attach(active, attached);
        return themes.list(p).stream().filter(t -> attach(t, attached)).map(t -> J.obj(
                "name", t.name, "description", t.description, "uploadedById", Ids.enc(Ids.MEMBER, t.uploadedByMemberId), "uploadedBy", t.uploadedByName,
                "active", active != null && t.id.equals(active.id), "createdAt", t.createdAt, "packageFileId", Ids.enc(Ids.THEME, t.id))).toList();
    }

    private boolean attach(ProjectTheme t, Attachments attached) {
        String id = Ids.enc(Ids.THEME, t.id);
        return attached.found.containsKey(id)
                || attached.add(id, t.name + ".zip", "application/zip", () -> new ByteArrayInputStream(themes.zip(t)), t.size) != null;
    }

    /** A flat list: elements that show another board carry its id, so nesting (even in cycles) is written once. */
    private List<Map<String, Object>> blackboards(Project p, boolean withFiles, Attachments attached) {
        blackboards.main(p);
        return p.getBlackboards().stream().map(b -> {
            Map<String, Object> board = views.blackboard(b);
            board.remove("createdById"); // a user, not someone in "members"
            board.put("elements", b.getElements().stream().map(el -> {
                Map<String, Object> m = views.element(el);
                if (!withFiles) return m;
                String id = Ids.enc(Ids.ELEMENT, el.getId());
                blackboardFiles.find(el.getImageUrl()).ifPresent(path -> m.put("imageFileId",
                        attached.add(id + "-image", path.getFileName().toString(), path.toString().endsWith(".png") ? "image/png" : "image/jpeg", path)));
                blackboardFiles.find(el.getPdfUrl()).ifPresent(path -> m.put("pdfFileId",
                        attached.add(id + "-pdf", Objects.requireNonNullElse(el.getPdfFileName(), "document.pdf"), "application/pdf", path)));
                return m;
            }).toList());
            return board;
        }).toList();
    }
}
