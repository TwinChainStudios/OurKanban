package com.twinchainstudios.ourkanban.api.transfer;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.api.transfer.ProjectFile.*;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.model.domain.EventType;
import com.twinchainstudios.ourkanban.repository.domain.*;
import com.twinchainstudios.ourkanban.service.domain.BlackboardImageStorageService;
import com.twinchainstudios.ourkanban.service.domain.PdfStorageService;
import com.twinchainstudios.ourkanban.service.domain.TaskDrawerService;
import jakarta.persistence.EntityManager;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;

/**
 * Creates a project from a {@link ProjectFile}. The file is not trusted: every id in it is
 * translated to an object created here (or dropped), texts are cut to size, links must be web
 * links, images are decoded and written again, and it never grants anyone a role. A value that
 * makes no sense is left out instead of making the whole import fail.
 *
 * It writes the rows itself rather than going through TaskOps and the like, because a project
 * that is only now being filled should not notify people or log every task as new.
 */
@Service
public class ProjectImporter {

    private static final int MAX_TASKS = 10_000, MAX_EVENTS = 10_000, MAX_COLUMNS = 200, MAX_LABELS = 1_000,
            MAX_ELEMENTS = 3_000, MAX_COMMENTS = 5_000, MAX_CHECKLIST = 1_000, MAX_ATTACHMENTS = 100, MAX_BOARD_SPAN = 200, MAX_PEOPLE = 500;

    private final EntityManager em;
    private final Access access;
    private final Views views;
    private final ProjectOps ops;
    private final RoleOps roles;
    private final CustomFields customFields;
    private final BlackboardOps blackboards;
    private final FileStore fileStore;
    private final BlackboardImageStorageService images;
    private final PdfStorageService pdfs;
    private final ActivityService activity;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final DashboardColumnRepository columns;
    private final ThemeOps themes;

    public ProjectImporter(EntityManager em, Access access, Views views, ProjectOps ops, RoleOps roles, CustomFields customFields,
                           BlackboardOps blackboards, FileStore fileStore, BlackboardImageStorageService images,
                           PdfStorageService pdfs, ActivityService activity, ProjectRepository projects,
                           ProjectMemberRepository members, DashboardColumnRepository columns, ThemeOps themes) {
        this.em = em;
        this.access = access;
        this.views = views;
        this.ops = ops;
        this.roles = roles;
        this.customFields = customFields;
        this.blackboards = blackboards;
        this.fileStore = fileStore;
        this.images = images;
        this.pdfs = pdfs;
        this.activity = activity;
        this.projects = projects;
        this.members = members;
        this.columns = columns;
        this.themes = themes;
    }

    /**
     * @param name       overrides the name in the file
     * @param sections   {@code tasks, events, blackboard, labels, themes}; empty means everything
     * @param keepPeople false makes everything the importer's own, with nobody assigned
     * @param userFor    the member of the group each person in the file is, or null for a temporary name
     */
    public record Options(String name, Set<String> sections, boolean keepPeople, Function<Person, Long> userFor) {
        boolean has(String section) {
            return sections.isEmpty() || sections.contains(section);
        }
    }

    public record Result(Project project, Map<String, Object> created, List<String> warnings) {}

    // ---------- before importing ----------

    public Map<String, Object> summary(ProjectFile f) {
        return J.obj("name", f.project() == null ? null : f.project().name(),
                "columns", f.columns().size(), "labels", f.labels().size(), "tasks", f.tasks().size(), "drawers", f.drawers().size(),
                "events", f.events().size(), "blackboards", f.blackboards().size(), "themes", f.themes().size(),
                "blackboardElements", f.blackboards().stream().mapToInt(b -> ProjectFile.clean(b.elements()).size()).sum());
    }

    /** The people the file mentions, with who they may be in the group. Nothing is assumed: the leader decides. */
    public List<Map<String, Object>> people(ProjectFile f, WorkGroup g) {
        Map<String, Long> byUsername = new HashMap<>();
        for (User u : g.getUsers()) byUsername.put(u.getUsername().toLowerCase(), u.getId());
        return mentioned(f).stream().map(p -> J.obj("id", p.id(), "name", displayName(p), "username", Lenient.text(p.account(), 100),
                "suggestedUserId", Ids.enc(Ids.USER, p.account() == null ? null : byUsername.get(p.account().toLowerCase())))).toList();
    }

    private static String displayName(Person p) {
        return Lenient.text(p.displayName(), 100, Lenient.text(p.account(), 100, "Unknown"));
    }

    /** Members who did nothing and have nothing assigned are not worth a temporary name. */
    private static List<Person> mentioned(ProjectFile f) {
        Set<String> ids = new HashSet<>();
        for (TaskItem t : f.tasks()) {
            ids.add(t.authorId());
            ids.addAll(ProjectFile.clean(t.assigneeIds()));
            ids.addAll(ProjectFile.clean(t.watcherIds()));
            for (CheckItem c : ProjectFile.clean(t.checklistItems())) ids.add(c.assigneeId());
            for (Link a : ProjectFile.clean(t.attachments())) ids.add(a.addedById());
            if (t.customFields() != null) for (Object v : t.customFields().values()) if (v instanceof String s) ids.add(s);
            for (CommentItem c : ProjectFile.clean(t.comments())) {
                ids.add(c.authorId());
                ids.addAll(ProjectFile.clean(c.mentions()));
                if (c.reactions() != null) for (List<String> by : c.reactions().values()) ids.addAll(ProjectFile.clean(by));
            }
        }
        for (EventItem e : f.events()) {
            ids.add(e.authorId());
            ids.addAll(ProjectFile.clean(e.attendeeIds()));
        }
        for (Board b : f.blackboards()) for (Element el : ProjectFile.clean(b.elements())) ids.add(el.creatorId());
        for (Notice n : f.announcements()) ids.add(n.authorId());
        for (ThemeItem t : f.themes()) ids.add(t.uploadedById());
        return f.members().stream().filter(p -> p.id() != null && ids.contains(p.id())).toList();
    }

    public void check(ProjectFile f) {
        limit("columns", f.columns().size(), MAX_COLUMNS);
        limit("drawers", f.drawers().size(), TaskDrawerService.MAX_DRAWERS);
        limit("labels", f.labels().size(), MAX_LABELS);
        limit("tasks", f.tasks().size(), MAX_TASKS);
        limit("events", f.events().size(), MAX_EVENTS);
        limit("blackboards", f.blackboards().size(), BlackboardOps.MAX_BOARDS);
        limit("themes", f.themes().size(), ThemeOps.MAX_THEMES);
        for (Board b : f.blackboards()) limit("elements on a blackboard", ProjectFile.clean(b.elements()).size(), MAX_ELEMENTS);
        for (TaskItem t : f.tasks()) limit("comments on a task", ProjectFile.clean(t.comments()).size(), MAX_COMMENTS);
        limit("people", mentioned(f).size(), MAX_PEOPLE);
    }

    private static void limit(String what, int count, int max) {
        if (count > max) throw ApiException.invalid("fileId", "too_many", "has " + count + " " + what + "; the most that can be imported is " + max);
    }

    // ---------- importing ----------

    public Result run(WorkGroup g, ProjectFile f, Map<String, Embedded> files, Options options) {
        check(f);
        Run run = new Run(f, files, options);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) run.discardFiles();
            }
        });
        return run.start(g);
    }

    /** One import: the translation from the file's ids to the new objects. */
    private final class Run {
        final ProjectFile file;
        final Map<String, Embedded> embedded;
        final Options options;
        final Map<String, Integer> skipped = new LinkedHashMap<>();

        Project p;
        ProjectMember me;
        final Map<String, ProjectMember> people = new HashMap<>();
        final Map<String, DashboardColumn> columnOf = new HashMap<>();
        final Map<String, TaskDrawer> drawerOf = new HashMap<>();
        final Map<String, Long> labelOf = new HashMap<>();
        final Map<String, Task> taskOf = new HashMap<>();
        final Map<String, Event> eventOf = new HashMap<>();
        final Map<String, StoredFile> storedOf = new HashMap<>();
        final List<Long> elementsWithFiles = new ArrayList<>();
        int temporary = 0, themesCreated = 0;

        record Dates(String table, Long id, Instant created, Instant updated) {}
        final List<Dates> dates = new ArrayList<>();

        Run(ProjectFile file, Map<String, Embedded> embedded, Options options) {
            this.file = file;
            this.embedded = embedded;
            this.options = options;
        }

        void skip(String what) {
            skipped.merge(what, 1, Integer::sum);
        }

        void discardFiles() {
            storedOf.values().forEach(fileStore::discard);
            for (Long id : elementsWithFiles) {
                images.delete(id);
                pdfs.delete(id);
            }
        }

        Result start(WorkGroup g) {
            Info info = file.project() == null ? new Info(null, null, null, null) : file.project();
            String name = Lenient.text(options.name() != null ? options.name() : info.name(), 200, "Imported project");
            Set<String> taken = new HashSet<>();
            for (Project other : g.getProjects()) taken.add(other.getName().toLowerCase());
            String unique = name;
            for (int i = 2; taken.contains(unique.toLowerCase()); i++) unique = name + " (" + i + ")";
            Long id = ops.create(g, unique, Lenient.text(info.description(), 10000), Lenient.color(info.color()), null).getId();
            // Read it again, so that its lists have the columns and members it was created with.
            views.flushAndClear();
            p = projects.findById(id).orElseThrow();
            me = access.member(p);

            if (options.keepPeople()) createPeople();
            createColumns();
            if (options.has("labels")) createLabels();
            if (info.structure() != null) createStructure(info.structure());
            if (options.has("tasks")) {
                createDrawers();
                createTasks();
            }
            if (options.has("events")) createEvents();
            if (options.has("blackboard")) createBlackboards();
            createAnnouncements();
            if (options.has("themes")) createThemes();
            em.flush();
            restoreDates();

            Map<String, Object> created = J.obj("columns", columnOf.size(), "labels", labelOf.size(), "tasks", taskOf.size(), "drawers", drawerOf.size(),
                    "events", eventOf.size(), "blackboards", options.has("blackboard") ? file.blackboards().size() : 0, "themes", themesCreated,
                    "files", storedOf.size() + elementsWithFiles.size(), "temporaryNames", temporary);
            List<String> warnings = skipped.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).toList();
            activity.event("project.imported").project(p.getWorkGroup().getId(), id).subject("PROJECT", Ids.enc(Ids.PROJECT, id), p.getName())
                    .data(created).save();
            views.flushAndClear();
            return new Result(projects.findById(id).orElseThrow(), created, warnings);
        }

        // ----- people -----

        void createPeople() {
            for (Person person : mentioned(file)) {
                Long userId = options.userFor().apply(person);
                ProjectMember m = userId == null ? null : members.findByProjectIdAndUserId(p.getId(), userId).orElse(null);
                if (m == null) {
                    m = new ProjectMember();
                    m.setProject(p);
                    m.setDisplayName(displayName(person));
                    em.persist(m);
                    temporary++;
                }
                people.put(person.id(), m);
            }
        }

        ProjectMember author(String id) {
            return people.getOrDefault(id, me);
        }

        Long memberId(String id) {
            ProjectMember m = people.get(id);
            return m == null ? null : m.getId();
        }

        List<Long> memberIds(List<String> ids) {
            return ProjectFile.clean(ids).stream().map(this::memberId).filter(Objects::nonNull).distinct().toList();
        }

        // ----- structure -----

        void createColumns() {
            if (file.columns().isEmpty()) return;
            for (DashboardColumn c : new ArrayList<>(p.getColumns())) {
                p.getColumns().remove(c);
                views.dropExt(ColumnExt.class, c.getId());
                columns.delete(c);
            }
            em.flush();
            Set<String> used = new HashSet<>();
            int position = 0;
            for (Column item : file.columns()) {
                String name = Lenient.text(item.name(), 200, "Column");
                String unique = name;
                for (int i = 2; !used.add(unique.toLowerCase()); i++) unique = name + " " + i;
                DashboardColumn c = new DashboardColumn();
                c.setName(unique);
                c.setPosition(position++);
                c.setProject(p);
                em.persist(c);
                p.getColumns().add(c);
                ColumnExt e = views.ext(c);
                e.color = Lenient.color(item.color());
                e.wipLimit = item.wipLimit() == null || item.wipLimit() < 1 ? null : item.wipLimit();
                e.done = item.isDone();
                columnOf.put(item.id() == null ? "#" + position : item.id(), c);
            }
        }

        void createLabels() {
            Set<String> used = new HashSet<>();
            for (Tag item : file.labels()) {
                String name = Lenient.text(item.name(), 45, "label");
                String unique = name;
                for (int i = 2; !used.add(unique.toLowerCase()); i++) unique = name + " " + i;
                Label l = new Label();
                l.projectId = p.getId();
                l.name = unique;
                l.color = Objects.requireNonNullElse(Lenient.color(item.color()), "#A3A3A3");
                em.persist(l);
                labelOf.put(item.id() == null ? "#" + l.id : item.id(), l.id);
            }
        }

        void createStructure(Structure s) {
            Set<String> names = new HashSet<>();
            for (Role r : roles.list(p)) names.add(r.getName().toLowerCase());
            for (RoleItem item : ProjectFile.clean(s.roles())) {
                String name = Lenient.text(item.name(), 60, "Role");
                if (names.size() >= 100 || !names.add(name.toLowerCase())) continue;
                Role r = new Role(name, p);
                roles.setPermissions(r, ProjectFile.clean(item.permissions()).stream().filter(Perms.ALL::contains).toList());
                em.persist(r);
                p.getRoles().add(r);
            }
            ProjectExt ext = views.ext(p);
            if (s.customFields() != null) {
                try {
                    ext.customFields = views.writeJson(customFields.parseDefinitions(ProjectFile.clean(s.customFields()).stream().map(Patch::of).toList()));
                } catch (ApiException e) {
                    skip("set of custom fields that is not valid");
                }
            }
            if (s.settings() != null) {
                Map<String, Object> settings = new LinkedHashMap<>();
                DashboardColumn first = columnOf.get(String.valueOf(s.settings().get("defaultColumnId")));
                if (first != null) settings.put("defaultColumnId", Ids.enc(Ids.COLUMN, first.getId()));
                for (String key : List.of("wipLimitsEnabled", "allowGuestComments")) {
                    if (s.settings().get(key) instanceof Boolean b) settings.put(key, b);
                }
                if (s.settings().get("estimateUnit") instanceof String u && Set.of("POINTS", "HOURS").contains(u)) settings.put("estimateUnit", u);
                ext.settings = views.writeJson(settings);
            }
        }

        // ----- tasks -----

        void createDrawers() {
            for (Drawer item : file.drawers()) {
                TaskDrawer d = new TaskDrawer();
                d.setProject(p);
                d.setName(Lenient.text(item.name(), TaskDrawer.MAX_NAME_LENGTH, "Drawer"));
                d.setStartDate(Lenient.date(item.startDate()));
                d.setEndDate(Lenient.date(item.endDate()));
                if (d.getStartDate() != null && d.getEndDate() != null && d.getEndDate().isBefore(d.getStartDate())) d.setEndDate(null);
                d.setPosition(drawerOf.size());
                em.persist(d);
                p.getDrawers().add(d);
                drawerOf.put(item.id() == null ? "#" + d.getId() : item.id(), d);
            }
        }

        void createTasks() {
            DashboardColumn first = p.getColumns().stream().min(Comparator.comparingInt(DashboardColumn::getPosition)).orElseThrow();
            Set<Long> done = views.doneColumnIds(p);
            Set<String> fields = new HashSet<>();
            for (Map<String, Object> def : customFields.definitions(p)) fields.add((String) def.get("key"));
            ProjectExt project = views.ext(p);
            Set<Long> numbers = new HashSet<>();
            for (TaskItem item : file.tasks()) if (validNumber(item.number())) numbers.add(item.number());
            long next = numbers.stream().mapToLong(Long::longValue).max().orElse(0) + 1;
            double position = 0;
            for (TaskItem item : file.tasks()) {
                Task t = new Task();
                t.setProject(p);
                t.setAuthor(author(item.authorId()));
                t.setAssignee(ProjectFile.clean(item.assigneeIds()).stream().map(people::get).filter(Objects::nonNull).findFirst().orElse(null));
                t.setTitle(Lenient.text(item.title(), 255, "Untitled"));
                t.setDescription(Objects.requireNonNullElse(Lenient.text(item.description(), 5000), ""));
                t.setPriority(oneOf(TaskPriority.class, item.priority(), TaskPriority.MEDIUM));
                t.setColumn(columnOf.getOrDefault(item.columnId(), first));
                t.setDrawer(drawerOf.get(item.drawerId()));
                t.setStartDate(Lenient.date(item.startDate()));
                t.setEndDate(Lenient.date(item.endDate()));
                if (t.getStartDate() != null && t.getEndDate() != null && t.getEndDate().isBefore(t.getStartDate())) t.setStartDate(null);
                em.persist(t);

                TaskExt e = new TaskExt();
                e.task = t;
                e.projectId = p.getId();
                e.number = validNumber(item.number()) && numbers.remove(item.number()) ? item.number() : (Long) next++;
                position += 1024;
                e.position = item.position() == null || !Double.isFinite(item.position()) ? position : item.position();
                e.estimate = item.estimate() == null || !Double.isFinite(item.estimate()) ? null : item.estimate();
                e.archived = Boolean.TRUE.equals(item.archived());
                if (done.contains(t.getColumn().getId())) e.completedAt = Lenient.past(item.completedAt());
                e.customFields = customFieldValues(item.customFields(), fields);
                em.persist(e);
                taskOf.put(item.id() == null ? "#" + t.getId() : item.id(), t);
                dates.add(new Dates("tasks", t.getId(), Lenient.past(item.createdAt()), Lenient.past(item.updatedAt())));

                ProjectFile.clean(item.labelIds()).stream().map(labelOf::get).filter(Objects::nonNull).distinct().forEach(labelId -> {
                    TaskLabel l = new TaskLabel();
                    l.taskId = t.getId();
                    l.labelId = labelId;
                    em.persist(l);
                });
                createChecklist(t, item);
                createComments(t, item);
                createAttachments(t, item);
                for (Long memberId : memberIds(item.watcherIds())) {
                    ProjectMember m = em.find(ProjectMember.class, memberId);
                    if (m.isPlaceholder()) continue; // watching only means being notified
                    TaskWatcher w = new TaskWatcher();
                    w.taskId = t.getId();
                    w.userId = m.accountId();
                    em.persist(w);
                }
            }
            project.nextTaskNumber = next;
            for (TaskItem item : file.tasks()) {
                Task t = item.id() == null ? null : taskOf.get(item.id());
                if (t == null) continue;
                ProjectFile.clean(item.blockedBy()).stream().map(taskOf::get).filter(b -> b != null && b != t).distinct().forEach(b -> {
                    TaskDependency d = new TaskDependency();
                    d.taskId = t.getId();
                    d.blockedById = b.getId();
                    em.persist(d);
                });
            }
        }

        boolean validNumber(Long n) {
            return n != null && n > 0 && n < 1_000_000_000L;
        }

        /** Keeps the values that fit their field; "user" fields point to the new members. */
        String customFieldValues(Map<String, Object> values, Set<String> fields) {
            if (values == null || values.isEmpty() || fields.isEmpty()) return null;
            String json = null;
            for (Map.Entry<String, Object> v : values.entrySet()) {
                if (!fields.contains(v.getKey())) continue;
                Object value = v.getValue() instanceof String s && people.containsKey(s) ? Ids.enc(Ids.MEMBER, memberId(s)) : v.getValue();
                try {
                    json = customFields.merge(p, json, Patch.of(J.obj(v.getKey(), value)), false);
                } catch (RuntimeException e) {
                    skip("custom field values that are not valid");
                }
            }
            return json;
        }

        void createChecklist(Task t, TaskItem item) {
            int position = 0;
            for (CheckItem c : ProjectFile.clean(item.checklistItems())) {
                if (position >= MAX_CHECKLIST) break;
                ChecklistItem i = new ChecklistItem();
                i.taskId = t.getId();
                i.text = Lenient.text(c.text(), 1000, "");
                i.done = Boolean.TRUE.equals(c.done());
                i.position = position++;
                i.assigneeMemberId = memberId(c.assigneeId());
                em.persist(i);
            }
        }

        void createComments(Task t, TaskItem item) {
            Map<String, Comment> byId = new HashMap<>();
            for (CommentItem c : ProjectFile.clean(item.comments())) {
                String body = Lenient.text(c.body(), 10000);
                if (body == null) continue;
                Comment cm = new Comment();
                cm.taskId = t.getId();
                cm.projectId = p.getId();
                cm.authorMemberId = author(c.authorId()).getId();
                cm.body = body;
                cm.mentions = J.joinCsv(memberIds(c.mentions()).stream().limit(100).toList());
                Comment parent = byId.get(c.parentId()); // replies come after what they answer
                if (parent != null) cm.parentId = parent.parentId != null ? parent.parentId : parent.id;
                cm.createdAt = Objects.requireNonNullElseGet(Lenient.past(c.createdAt()), Instant::now);
                cm.updatedAt = Objects.requireNonNullElse(Lenient.past(c.updatedAt()), cm.createdAt);
                cm.editedAt = Lenient.past(c.editedAt());
                em.persist(cm);
                if (c.id() != null) byId.put(c.id(), cm);
                if (c.reactions() == null) continue;
                c.reactions().entrySet().stream().limit(50).forEach(r -> {
                    String emoji = r.getKey();
                    if (emoji.isBlank() || emoji.length() > 32 || emoji.codePoints().anyMatch(Character::isWhitespace)) return;
                    for (Long memberId : memberIds(r.getValue())) {
                        CommentReaction reaction = new CommentReaction();
                        reaction.commentId = cm.id;
                        reaction.memberId = memberId;
                        reaction.emoji = emoji;
                        em.persist(reaction);
                    }
                });
            }
        }

        void createAttachments(Task t, TaskItem item) {
            for (Link link : ProjectFile.clean(item.attachments()).stream().limit(MAX_ATTACHMENTS).toList()) {
                TaskAttachment a = new TaskAttachment();
                if (link.fileId() != null) {
                    StoredFile f = stored(link.fileId());
                    if (f == null) {
                        skip("attached files that are missing or too big");
                        continue;
                    }
                    a.fileId = f.id;
                } else {
                    a.url = Lenient.url(link.url(), 2000);
                    if (a.url == null) {
                        skip("attached links that are not web addresses");
                        continue;
                    }
                }
                a.taskId = t.getId();
                ProjectMember addedBy = author(link.addedById());
                if (addedBy.isPlaceholder()) a.addedByMemberId = addedBy.getId();
                else a.addedByUserId = addedBy.accountId();
                a.createdAt = Objects.requireNonNullElseGet(Lenient.past(link.createdAt()), Instant::now);
                em.persist(a);
            }
        }

        StoredFile stored(String fileId) {
            StoredFile known = storedOf.get(fileId);
            Embedded f = embedded.get(fileId);
            if (known != null || f == null) return known;
            try (InputStream in = Files.newInputStream(f.path())) {
                StoredFile s = fileStore.store(in, Lenient.text(f.name(), 200, "file"), mimeType(f.mimeType()), access.ctx().userId, p.getId());
                storedOf.put(fileId, s);
                return s;
            } catch (IOException | ApiException e) {
                return null;
            }
        }

        String mimeType(String raw) {
            try {
                return raw == null || raw.length() > 100 ? null : MediaType.parseMediaType(raw).toString();
            } catch (InvalidMediaTypeException e) {
                return null;
            }
        }

        // ----- events -----

        void createEvents() {
            for (EventItem item : file.events()) {
                Instant starts = Lenient.instant(item.startsAt());
                if (starts == null) {
                    skip("events without a valid date");
                    continue;
                }
                String title = Lenient.text(item.title(), 5000, "Untitled");
                Event e = new Event();
                e.setProject(p);
                e.setAuthor(author(item.authorId()));
                e.setText(title);
                e.setDate(LocalDateTime.ofInstant(starts, ZoneOffset.UTC));
                EventType type = EventType.Other;
                for (EventType t : EventType.values()) if (t.name().equalsIgnoreCase(item.type())) type = t;
                e.setType(type);
                em.persist(e);
                EventExt x = new EventExt();
                x.event = e;
                x.title = title.length() > 255 ? null : title; // then it is read from the text
                x.description = Lenient.text(item.description(), 10000);
                Instant ends = Lenient.instant(item.endsAt());
                x.endsAt = ends == null || ends.isBefore(starts) ? null : ends;
                x.allDay = Boolean.TRUE.equals(item.allDay());
                x.location = Lenient.text(item.location(), 1000);
                x.recurrence = recurrence(item.recurrence());
                x.exdates = J.joinCsv(ProjectFile.clean(item.exceptionDates()).stream().map(Lenient::date).filter(Objects::nonNull)
                        .map(LocalDate::toString).distinct().limit(180).toList());
                em.persist(x);
                eventOf.put(item.id() == null ? "#" + e.getId() : item.id(), e);
                dates.add(new Dates("events", e.getId(), Lenient.past(item.createdAt()), Lenient.past(item.updatedAt())));

                Map<Long, String> answers = new HashMap<>();
                if (item.rsvps() != null) item.rsvps().forEach((id, answer) -> { if (memberId(id) != null) answers.put(memberId(id), answer); });
                for (Long memberId : memberIds(item.attendeeIds())) {
                    EventAttendee a = new EventAttendee();
                    a.eventId = e.getId();
                    a.memberId = memberId;
                    String answer = answers.get(memberId);
                    if (answer != null && Set.of("ACCEPTED", "DECLINED", "TENTATIVE").contains(answer)) a.response = answer;
                    em.persist(a);
                }
                ProjectFile.clean(item.linkedTaskIds()).stream().map(taskOf::get).filter(Objects::nonNull).distinct().forEach(t -> {
                    EventTaskLink l = new EventTaskLink();
                    l.eventId = e.getId();
                    l.taskId = t.getId();
                    em.persist(l);
                });
            }
        }

        String recurrence(String rrule) {
            if (rrule == null || rrule.isBlank() || rrule.length() > 500) return null;
            try {
                Recurrence.validate(rrule);
                return rrule;
            } catch (RuntimeException e) {
                skip("repetition rules that are not valid");
                return null;
            }
        }

        // ----- blackboards -----

        /** Creates every board first, so elements can show boards that come later in the list. */
        void createBlackboards() {
            if (file.blackboards().isEmpty()) return;
            Board mainItem = file.blackboards().stream().filter(b -> Boolean.TRUE.equals(b.main())).findFirst().orElse(file.blackboards().get(0));
            Map<String, Blackboard> boardOf = new HashMap<>();
            List<Blackboard> created = new ArrayList<>();
            for (Board item : file.blackboards()) {
                String name = Lenient.text(item.name(), Blackboard.MAX_NAME_LENGTH);
                Blackboard b;
                if (item == mainItem) {
                    b = blackboards.main(p);
                    b.setName(name);
                } else {
                    b = blackboards.create(p, name, access.ctx().userId);
                }
                b.setListPosition(created.size());
                setBounds(b, item.bounds());
                created.add(b);
                if (item.id() != null) boardOf.put(item.id(), b);
            }
            for (int i = 0; i < created.size(); i++) {
                boolean[][] taken = new boolean[MAX_BOARD_SPAN][MAX_BOARD_SPAN];
                for (Element item : ProjectFile.clean(file.blackboards().get(i).elements())) createElement(created.get(i), item, boardOf, taken);
            }
        }

        void setBounds(Blackboard b, Bounds bounds) {
            if (bounds == null) return;
            b.setMinRow(Lenient.between(bounds.minRow(), -10_000, 10_000, 0));
            b.setMinCol(Lenient.between(bounds.minCol(), -10_000, 10_000, 0));
            b.setMaxRow(Lenient.between(bounds.maxRow(), b.getMinRow(), b.getMinRow() + MAX_BOARD_SPAN - 1, b.getMinRow() + 5));
            b.setMaxCol(Lenient.between(bounds.maxCol(), b.getMinCol(), b.getMinCol() + MAX_BOARD_SPAN - 1, b.getMinCol() + 5));
        }

        void createElement(Blackboard b, Element item, Map<String, Blackboard> boardOf, boolean[][] taken) {
            AttachmentType type = oneOf(AttachmentType.class, item.attachmentType(), AttachmentType.NONE);
            BlackboardElement el = new BlackboardElement();
            el.setTextContent(Lenient.text(item.text(), 2000));
            el.setType(ElementType.TEXT);
            Embedded file = null;
            switch (type) {
                case IMAGE -> {
                    el.setType(el.getTextContent() == null ? ElementType.IMAGE : ElementType.BOTH);
                    file = embedded.get(item.imageFileId());
                    // Boards can also show an image from another website.
                    String address = item.imageUrl() != null && item.imageUrl().startsWith("http") ? Lenient.url(item.imageUrl(), 500) : null;
                    if (file == null && address == null) {
                        skip("images that are not in the file");
                        return;
                    }
                    if (file == null) el.setImageUrl(address);
                }
                case PDF -> {
                    file = embedded.get(item.pdfFileId());
                    if (file == null) {
                        skip("PDFs that are not in the file");
                        return;
                    }
                }
                case LINK -> {
                    el.setLinkUrl(item.link() == null ? null : Lenient.url(item.link().url(), 2000));
                    if (el.getLinkUrl() == null) {
                        skip("links that are not web addresses");
                        return;
                    }
                }
                case BLACKBOARD_REFERENCE -> {
                    el.setLinkedBlackboard(item.reference() == null ? null : boardOf.get(item.reference().id()));
                    if (el.getLinkedBlackboard() == null || el.getLinkedBlackboard() == b) return;
                }
                case TASK_REFERENCE -> {
                    Task t = item.reference() == null ? null : taskOf.get(item.reference().id());
                    if (t == null) return;
                    el.setLinkUrl(Views.REF_PREFIX + "TASK:" + t.getId());
                }
                case EVENT_REFERENCE -> {
                    Event e = item.reference() == null ? null : eventOf.get(item.reference().id());
                    if (e == null) return;
                    el.setLinkUrl(Views.REF_PREFIX + "EVENT:" + e.getId());
                }
                default -> type = AttachmentType.NONE;
            }
            el.setAttachmentType(type);
            el.setBlackboard(b);
            el.setCreator(author(item.creatorId()));
            el.setWidth(Lenient.between(item.width(), 1, 50, 1));
            el.setHeight(Lenient.between(item.height(), 1, 50, 1));
            el.setCreatedAt(Objects.requireNonNullElseGet(Lenient.past(item.createdAt()), Instant::now));
            if (place(b, el, item, taken)) {
                el.setRow(item.row());
                el.setCol(item.col());
            } else {
                el.setShelfPosition(Lenient.between(item.shelfPosition(), 0, 1_000_000, 0));
            }
            em.persist(el);
            b.getElements().add(el);
            if (file != null && !storeFile(el, file)) {
                b.getElements().remove(el);
                em.remove(el);
            }
        }

        /** Whether the element fits where the file says. If not it goes to the shelf, never on top of another. */
        boolean place(Blackboard b, BlackboardElement el, Element item, boolean[][] taken) {
            if (item.row() == null || item.col() == null) return false;
            long top = (long) item.row() - b.getMinRow(), left = (long) item.col() - b.getMinCol();
            if (top < 0 || left < 0 || top + el.getHeight() - 1 > b.getMaxRow() - b.getMinRow()
                    || left + el.getWidth() - 1 > b.getMaxCol() - b.getMinCol()) return false;
            for (int pass = 0; pass < 2; pass++) {
                for (int r = (int) top; r < top + el.getHeight(); r++) {
                    for (int c = (int) left; c < left + el.getWidth(); c++) {
                        if (pass == 1) taken[r][c] = true;
                        else if (taken[r][c]) return false;
                    }
                }
            }
            return true;
        }

        /** Goes through the same checks as an upload: the image is decoded and written again, the PDF inspected. */
        boolean storeFile(BlackboardElement el, Embedded f) {
            elementsWithFiles.add(el.getId());
            try {
                if (Files.size(f.path()) > FileStore.MAX_BYTES) throw new IOException("too big");
                BytesMultipartFile content = new BytesMultipartFile(Files.readAllBytes(f.path()), Lenient.text(f.name(), 200, "document.pdf"), f.mimeType());
                if (el.getAttachmentType() == AttachmentType.IMAGE) {
                    el.setImageUrl(images.store(content, el.getId()));
                } else {
                    PdfStorageService.StoredPdf stored = pdfs.store(content, el.getId());
                    el.setPdfUrl(stored.pdfUrl());
                    el.setPdfThumbnailUrl(stored.thumbnailUrl());
                    el.setPdfFileName(stored.originalFileName());
                }
                return true;
            } catch (IOException | RuntimeException e) {
                elementsWithFiles.remove(el.getId());
                skip("images or PDFs that could not be read");
                return false;
            }
        }

        // ----- the rest -----

        void createAnnouncements() {
            List<Notice> oldestFirst = new ArrayList<>(file.announcements().stream().limit(500).toList());
            Collections.reverse(oldestFirst);
            for (Notice n : oldestFirst) {
                String text = Lenient.text(n.text(), 5000);
                if (text == null) continue;
                Announcement a = new Announcement();
                a.projectId = p.getId();
                a.authorMemberId = author(n.authorId()).getId();
                a.text = text;
                a.channels = "IN_APP";
                a.createdAt = Objects.requireNonNullElseGet(Lenient.past(n.createdAt()), Instant::now);
                em.persist(a);
            }
        }

        /** The oldest first, because they are listed by when they were added. */
        void createThemes() {
            List<ThemeItem> items = new ArrayList<>(file.themes());
            Collections.reverse(items);
            for (ThemeItem item : items) {
                Embedded f = embedded.get(item.packageFileId());
                try {
                    if (f == null || Files.size(f.path()) > ThemePackage.MAX_BYTES) throw new IOException("missing or too big");
                    themes.restore(p, Files.readAllBytes(f.path()), Lenient.text(item.name(), 100), Lenient.text(item.description(), 1000),
                            author(item.uploadedById()), Lenient.past(item.createdAt()));
                    themesCreated++;
                } catch (IOException | ApiException e) {
                    skip("themes that are missing or not valid");
                }
            }
        }

        /** Hibernate stamps rows when it writes them, so the original dates go in afterwards. */
        void restoreDates() {
            for (Dates d : dates) {
                if (d.created() == null) continue;
                em.createNativeQuery("UPDATE " + d.table() + " SET created_at = :created, updated_at = :updated WHERE id = :id")
                        .setParameter("created", d.created())
                        .setParameter("updated", d.updated() == null || d.updated().isBefore(d.created()) ? d.created() : d.updated())
                        .setParameter("id", d.id())
                        .executeUpdate();
            }
        }

        <E extends Enum<E>> E oneOf(Class<E> type, String raw, E fallback) {
            if (raw != null) for (E e : type.getEnumConstants()) if (e.name().equalsIgnoreCase(raw)) return e;
            return fallback;
        }
    }
}
