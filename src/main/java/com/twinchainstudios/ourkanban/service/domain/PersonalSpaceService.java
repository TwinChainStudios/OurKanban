package com.twinchainstudios.ourkanban.service.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.twinchainstudios.ourkanban.api.model.ChecklistItem;
import com.twinchainstudios.ourkanban.api.model.ProjectExt;
import com.twinchainstudios.ourkanban.api.model.TaskLabel;
import com.twinchainstudios.ourkanban.api.repo.ChecklistRepo;
import com.twinchainstudios.ourkanban.api.repo.LabelRepo;
import com.twinchainstudios.ourkanban.api.repo.ProjectExtRepo;
import com.twinchainstudios.ourkanban.api.repo.TaskLabelRepo;
import com.twinchainstudios.ourkanban.api.service.LiveSync;
import com.twinchainstudios.ourkanban.api.service.Views;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalDetailsResponse;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalDetailsResponse.LabelInfo;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalDetailsResponse.Progress;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalDetailsResponse.TaskDetails;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalLayout;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalProject;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalSpaceResponse;
import com.twinchainstudios.ourkanban.dto.domain.projects.ColumnInfo;
import com.twinchainstudios.ourkanban.dto.domain.projects.DrawerInfo;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;
import com.twinchainstudios.ourkanban.model.domain.PersonalBoardLayout;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.repository.domain.EventRepository;
import com.twinchainstudios.ourkanban.repository.domain.PersonalBoardLayoutRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskDrawerRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import com.twinchainstudios.ourkanban.service.domain.websockets.EventService;
import com.twinchainstudios.ourkanban.service.domain.websockets.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Reads all the projects of a user at once, and keeps how they arranged their personal board. */
@Service
public class PersonalSpaceService {

    private static final Logger log = LoggerFactory.getLogger(PersonalSpaceService.class);

    private final UserRepository users;
    private final WorkGroupRepository workGroups;
    private final ProjectExtRepo projectExt;
    private final DashboardColumnRepository columns;
    private final TaskDrawerRepository drawers;
    private final TaskRepository tasks;
    private final EventRepository events;
    private final LabelRepo labels;
    private final TaskLabelRepo taskLabels;
    private final ChecklistRepo checklists;
    private final PersonalBoardLayoutRepository layouts;
    private final ProjectMemberService projectMemberService;
    private final TaskService taskService;
    private final EventService eventService;
    private final Views views;
    private final LiveSync live;
    private final ObjectMapper mapper;

    public PersonalSpaceService(UserRepository users, WorkGroupRepository workGroups, ProjectExtRepo projectExt,
                                DashboardColumnRepository columns, TaskDrawerRepository drawers, TaskRepository tasks, EventRepository events,
                                LabelRepo labels, TaskLabelRepo taskLabels, ChecklistRepo checklists,
                                PersonalBoardLayoutRepository layouts, ProjectMemberService projectMemberService,
                                TaskService taskService, EventService eventService, Views views, LiveSync live,
                                ObjectMapper mapper) {
        this.users = users;
        this.workGroups = workGroups;
        this.projectExt = projectExt;
        this.columns = columns;
        this.drawers = drawers;
        this.tasks = tasks;
        this.events = events;
        this.labels = labels;
        this.taskLabels = taskLabels;
        this.checklists = checklists;
        this.layouts = layouts;
        this.projectMemberService = projectMemberService;
        this.taskService = taskService;
        this.eventService = eventService;
        this.views = views;
        this.live = live;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PersonalSpaceResponse getSpace(String username) {
        Long userId = userId(username);
        List<Project> projects = activeProjects(userId);
        List<Long> ids = projects.stream().map(Project::getId).toList();

        Map<Long, ProjectExt> ext = projectExt.findByProjectIdIn(ids).stream()
                .collect(Collectors.toMap(e -> e.projectId, Function.identity()));
        Map<Long, List<ColumnInfo>> columnsOf = columns.findByProjectIdInOrderByPositionAscIdAsc(ids).stream()
                .collect(Collectors.groupingBy(c -> c.getProject().getId(),
                        Collectors.mapping(ColumnInfo::from, Collectors.toList())));
        Map<Long, List<DrawerInfo>> drawersOf = drawers.findByProjectIdInOrderByPositionAscIdAsc(ids).stream()
                .map(DrawerInfo::from).collect(Collectors.groupingBy(DrawerInfo::projectId));

        return new PersonalSpaceResponse(
                userId,
                projects.stream()
                        .map(p -> new PersonalProject(p.getId(), p.getName(),
                                ext.containsKey(p.getId()) ? ext.get(p.getId()).color : null,
                                p.getWorkGroup().getName(),
                                columnsOf.getOrDefault(p.getId(), List.of()),
                                drawersOf.getOrDefault(p.getId(), List.of()),
                                projectMemberService.getMembers(p.getId())))
                        .toList(),
                tasks.findWithPeopleByProjectIdIn(ids).stream().map(taskService::toDto).toList(),
                events.findByProjectIdIn(ids).stream().map(eventService::toDto).toList(),
                layouts.findById(userId).map(this::read).orElse(null));
    }

    @Transactional(readOnly = true)
    public PersonalDetailsResponse getDetails(String username) {
        List<Project> projects = activeProjects(userId(username));
        List<Long> projectIds = projects.stream().map(Project::getId).toList();
        List<Long> taskIds = tasks.findIdsByProjectIdIn(projectIds);

        Map<Long, List<Long>> labelsOf = taskLabels.findByTaskIdIn(taskIds).stream()
                .collect(Collectors.groupingBy((TaskLabel l) -> l.taskId,
                        Collectors.mapping(l -> l.labelId, Collectors.toList())));
        Map<Long, List<ChecklistItem>> checklistOf = checklists.findByTaskIdIn(taskIds).stream()
                .collect(Collectors.groupingBy(i -> i.taskId));

        Set<Long> withDetails = new TreeSet<>(labelsOf.keySet());
        withDetails.addAll(checklistOf.keySet());
        return new PersonalDetailsResponse(
                withDetails.stream()
                        .map(id -> {
                            List<ChecklistItem> items = checklistOf.getOrDefault(id, List.of());
                            int done = (int) items.stream().filter(i -> i.done).count();
                            return new TaskDetails(id, labelsOf.getOrDefault(id, List.of()), new Progress(items.size(), done));
                        })
                        .toList(),
                labels.findByProjectIdInOrderByName(projectIds).stream()
                        .map(l -> new LabelInfo(l.id, l.projectId, l.name, l.color))
                        .toList(),
                projects.stream().flatMap(p -> views.doneColumnIds(p).stream()).toList());
    }

    /** Columns that are repeated, or are not in the user's projects, are left out. */
    @Transactional
    public void saveLayout(PersonalLayout layout, String username) {
        Long userId = userId(username);
        Set<Long> unplaced = columns
                .findByProjectIdInOrderByPositionAscIdAsc(activeProjects(userId).stream().map(Project::getId).toList())
                .stream().map(DashboardColumn::getId).collect(Collectors.toCollection(HashSet::new));
        PersonalLayout clean = new PersonalLayout(
                layout.lanes().stream()
                        .map(lane -> new PersonalLayout.Lane(
                                lane.name() == null || lane.name().isBlank() ? null : lane.name().trim(),
                                lane.columnIds().stream().filter(unplaced::remove).toList()))
                        .toList(),
                layout.hidden().stream().filter(unplaced::remove).toList());
        layouts.save(new PersonalBoardLayout(userId, write(clean)));
        live.personalLayoutChanged(userId, clean);
    }

    /** Back to placing each project's columns by their order. */
    @Transactional
    public void resetLayout(String username) {
        Long userId = userId(username);
        layouts.deleteById(userId);
        live.personalLayoutChanged(userId, null);
    }

    /** The projects of every group the user is in now, by name, without the archived ones. */
    private List<Project> activeProjects(Long userId) {
        List<Project> all = workGroups.findByUsers_Id(userId).stream().flatMap(g -> g.getProjects().stream()).toList();
        Set<Long> archived = projectExt.findByProjectIdIn(all.stream().map(Project::getId).toList()).stream()
                .filter(e -> e.archived).map(e -> e.projectId).collect(Collectors.toSet());
        return all.stream()
                .filter(p -> !archived.contains(p.getId()))
                .sorted(Comparator.comparing(Project::getName, String.CASE_INSENSITIVE_ORDER).thenComparing(Project::getId))
                .toList();
    }

    private Long userId(String username) {
        return users.findByUsername(username).map(User::getId)
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    private PersonalLayout read(PersonalBoardLayout saved) {
        try {
            return mapper.readValue(saved.getLayout(), PersonalLayout.class);
        } catch (JsonProcessingException e) {
            log.warn("Ignoring the unreadable board layout of user {}", saved.getUserId());
            return null;
        }
    }

    private String write(PersonalLayout layout) {
        try {
            return mapper.writeValueAsString(layout);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
