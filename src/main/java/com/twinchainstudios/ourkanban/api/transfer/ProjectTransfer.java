package com.twinchainstudios.ourkanban.api.transfer;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.api.transfer.ProjectFile.Embedded;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.EventRepository;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Takes projects out to files, brings them in from files, and copies them. */
@Service
public class ProjectTransfer {

    private static final Set<String> SECTIONS = Set.of("tasks", "events", "blackboard", "files", "announcements", "activity");

    private final ProjectExporter exporter;
    private final ProjectImporter importer;
    private final FileStore fileStore;
    private final StoredFileRepo files;
    private final LabelRepo labels;
    private final EventRepository events;
    private final Views views;
    private final Access access;
    private final ActivityService activity;

    public ProjectTransfer(ProjectExporter exporter, ProjectImporter importer, FileStore fileStore, StoredFileRepo files,
                           LabelRepo labels, EventRepository events, Views views, Access access, ActivityService activity) {
        this.exporter = exporter;
        this.importer = importer;
        this.fileStore = fileStore;
        this.files = files;
        this.labels = labels;
        this.events = events;
        this.views = views;
        this.access = access;
        this.activity = activity;
    }

    // ---------- export ----------

    public static void checkSections(Set<String> include) {
        for (String section : include) {
            if (!SECTIONS.contains(section)) throw ApiException.invalid("include", "enum", "contains an unknown section: " + section);
        }
    }

    /** Writes the project to a temporary file only the caller can read, and returns the job result. */
    public Map<String, Object> export(Project p, String format, Set<String> include) {
        Map<String, Object> result = new LinkedHashMap<>();
        String base = p.getName().replaceAll("[^\\p{L}\\p{N}._-]+", "-") + "-"
                + DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC).format(Instant.now());
        Long userId = access.ctx().userId;
        StoredFile f = switch (format) {
            case "JSON" -> fileStore.storeTemporary(out -> {
                ProjectExporter.Result written = exporter.write(p, include, out);
                result.put("exported", written.counts());
                result.put("omittedFiles", written.omittedFiles());
            }, base + ".json", "application/json", userId);
            case "CSV" -> fileStore.storeTemporary(text(csv(p)), base + ".csv", "text/csv", userId);
            case "ICS" -> fileStore.storeTemporary(text(Ics.calendar(p.getName(), events.findByProjectId(p.getId()), views, p.getTasks())),
                    base + ".ics", "text/calendar", userId);
            default -> throw ApiException.invalid("format", "enum", "must be JSON, CSV or ICS");
        };
        activity.event("project.exported").project(p.getWorkGroup().getId(), p.getId())
                .subject("PROJECT", Ids.enc(Ids.PROJECT, p.getId()), p.getName()).data(J.obj("format", format)).save();
        result.put("fileId", Ids.enc(Ids.FILE, f.id));
        result.put("file", fileStore.view(f));
        return result;
    }

    private static FileStore.Content text(String s) {
        return out -> out.write(s.getBytes(StandardCharsets.UTF_8));
    }

    private String csv(Project p) {
        StringBuilder sb = new StringBuilder(Csv.line("number", "title", "description", "column", "priority", "startDate", "endDate", "assignee", "labels", "status", "createdAt"));
        Map<String, String> labelNames = new HashMap<>();
        for (Label l : labels.findByProjectIdOrderByName(p.getId())) labelNames.put(Ids.enc(Ids.LABEL, l.id), l.name);
        List<Task> tasks = p.getTasks().stream().sorted(Comparator.comparing(Task::getId)).toList();
        List<Map<String, Object>> mapped = views.tasks(tasks, Set.of());
        for (int i = 0; i < tasks.size(); i++) {
            Task task = tasks.get(i);
            Map<String, Object> t = mapped.get(i);
            sb.append(Csv.line(t.get("number"), t.get("title"), t.get("description"), task.getColumn() == null ? null : task.getColumn().getName(),
                    t.get("priority"), t.get("startDate"), t.get("endDate"), task.getAssignee() == null ? null : task.getAssignee().getDisplayName(),
                    String.join(";", ((List<?>) t.get("labelIds")).stream().map(labelNames::get).filter(Objects::nonNull).toList()),
                    t.get("status"), t.get("createdAt")));
        }
        return sb.toString();
    }

    // ---------- import ----------

    /** What to import. {@code people} has the user each person in the file is; the others become temporary names. */
    public record Request(Long fileId, String source, Map<String, Object> mapping, String name, Map<String, Long> people) {}

    /** Checks the request against the group and the file, before anything is created. */
    public Request request(WorkGroup g, String fileId, String source, Map<String, Object> mapping, String name, Map<String, Object> people) {
        StoredFile f = files.findById(Ids.dec(Ids.FILE, fileId)).orElseThrow(() -> ApiException.notFound("File"));
        if (f.projectId != null) access.projectById(f.projectId, "PROJECT_VIEW");
        else if (!f.ownerUserId.equals(access.ctx().userId)) throw ApiException.notFound("File");
        Set<Long> inGroup = new HashSet<>();
        for (User u : g.getUsers()) inGroup.add(u.getId());
        Map<String, Long> users = new HashMap<>();
        people.forEach((personId, value) -> {
            if (value == null) return; // the same as leaving it out
            Long userId = Ids.tryDec(Ids.USER, value.toString());
            if (userId == null || !inGroup.contains(userId)) {
                throw ApiException.invalid("people." + personId, "not_in_group", "is not a user of this working group");
            }
            users.put(personId, userId);
        });
        return new Request(f.id, source, mapping, name, users);
    }

    public Map<String, Object> preview(WorkGroup g, Request r) {
        ProjectFile f = read(r, null, new HashMap<>());
        importer.check(f);
        Map<String, Object> summary = importer.summary(f);
        if (r.name() != null) summary.put("name", r.name());
        return J.obj("wouldCreate", summary, "people", importer.people(f, g));
    }

    public ProjectImporter.Result run(WorkGroup g, Request r) {
        return inTemporaryDirectory(dir -> {
            Map<String, Embedded> embedded = new HashMap<>();
            ProjectFile f = read(r, dir, embedded);
            return importer.run(g, f, embedded, new ProjectImporter.Options(r.name(), Set.of(), true, person -> r.people().get(person.id())));
        });
    }

    @SuppressWarnings("unchecked")
    private ProjectFile read(Request r, Path dir, Map<String, Embedded> embedded) {
        StoredFile stored = files.findById(r.fileId()).orElseThrow(() -> ApiException.notFound("File"));
        if (r.source().equals("OURKANBAN")) {
            if (!Files.exists(fileStore.path(stored))) throw ApiException.notFound("File content");
            return ProjectFile.read(fileStore.path(stored), dir, embedded);
        }
        if (stored.size > FileStore.MAX_BYTES) throw ApiException.invalid("fileId", "too_big", "can be at most " + FileStore.MAX_BYTES / (1024 * 1024) + " MB");
        String text = new String(fileStore.read(stored), StandardCharsets.UTF_8);
        try {
            return switch (r.source()) {
                case "TRELLO" -> ForeignFormats.trello((Map<String, Object>) views.readJson(text));
                case "CSV", "JIRA" -> ForeignFormats.csv(text, r.source().equals("JIRA"), r.mapping());
                default -> throw ApiException.invalid("source", "enum", "must be OURKANBAN, CSV, TRELLO or JIRA");
            };
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            // A list where there should be an object, and the like.
            throw ApiException.invalid("fileId", "format", "is not the kind of file it was said to be");
        }
    }

    // ---------- copy ----------

    /** @param include {@code tasks, events, blackboard, labels, members}; without members everything becomes the caller's */
    public Project duplicate(Project source, WorkGroup target, String name, Set<String> include) {
        Set<String> sections = new HashSet<>(include);
        boolean keepPeople = sections.remove("members");
        Set<String> written = new HashSet<>(sections);
        written.remove("labels"); // always in the file
        written.add("files");
        sections.add("files"); // so that it is never empty, which would mean everything
        Map<String, Long> userOf = new HashMap<>();
        Set<Long> inTarget = new HashSet<>();
        for (User u : target.getUsers()) inTarget.add(u.getId());
        for (ProjectMember m : source.getMembers()) {
            if (!m.isPlaceholder() && inTarget.contains(m.accountId())) userOf.put(Ids.enc(Ids.MEMBER, m.getId()), m.accountId());
        }
        return inTemporaryDirectory(dir -> {
            Path json = dir.resolve("project.json");
            try (OutputStream out = Files.newOutputStream(json)) {
                exporter.write(source, written, out);
            }
            Map<String, Embedded> embedded = new HashMap<>();
            ProjectFile f = ProjectFile.read(json, dir, embedded);
            return importer.run(target, f, embedded, new ProjectImporter.Options(name, sections, keepPeople, person -> userOf.get(person.id()))).project();
        });
    }

    private interface InDirectory<T> {
        T run(Path dir) throws IOException;
    }

    private static <T> T inTemporaryDirectory(InDirectory<T> work) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("ourkanban-transfer");
            return work.run(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not write the project to disk", e);
        } finally {
            if (dir != null) {
                try {
                    FileSystemUtils.deleteRecursively(dir);
                } catch (IOException ignored) {
                    // it is in the system's temporary directory
                }
            }
        }
    }
}
