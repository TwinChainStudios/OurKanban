package com.twinchainstudios.ourkanban.service.domain;

import com.twinchainstudios.ourkanban.dto.domain.projects.ProjectMemberResponse;
import com.twinchainstudios.ourkanban.dto.domain.groups.ProjectCapsuleResponse;
import com.twinchainstudios.ourkanban.dto.domain.groups.ProjectDetailsResponse;
import com.twinchainstudios.ourkanban.dto.domain.projects.CreateProjectRequest;
import com.twinchainstudios.ourkanban.dto.domain.projects.UpdateProjectRequest;
import com.twinchainstudios.ourkanban.exception.*;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;

import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final WorkGroupRepository workGroupRepository;
    private final UserRepository userRepository;
    private final ProjectMemberService projectMemberService;
    private final DashboardColumnRepository dashboardColumnRepository;

    public ProjectService(ProjectRepository projectRepository,
                           WorkGroupRepository workGroupRepository,
                           UserRepository userRepository,
                           ProjectMemberService projectMemberService,
                           DashboardColumnRepository dashboardColumnRepository) {
        this.projectRepository = projectRepository;
        this.workGroupRepository = workGroupRepository;
        this.userRepository = userRepository;
        this.projectMemberService = projectMemberService;
        this.dashboardColumnRepository = dashboardColumnRepository;
    }



@Transactional
public ProjectCapsuleResponse createProject(Long workGroupId, CreateProjectRequest request, String username) {
    User user = getUserOrThrow(username);
    WorkGroup workGroup = workGroupRepository.findById(workGroupId)
            .orElseThrow(() -> new NotFoundException("Group not found."));

    requireLeader(workGroup, user);

    Project project = new Project();
    project.setName(request.name());
    project.setWorkGroup(workGroup);    

    try {
        projectRepository.save(project);
    } catch (DataIntegrityViolationException e) {
        throw new ConflictException("A project with that name already exists in this group");
    }

    createDefaultColumns(project);
    projectMemberService.createDefaultMembers(project, workGroup.getUsers()); // ← new line
    //El usuario creador tiene por defecto los permisos de administrador en el proyecto, por lo que no es necesario agregarlo a la lista de miembros.
    // projectMemberService.createDefaultRoles(project, user); // ← new line

    return new ProjectCapsuleResponse(project.getId(), project.getName(), workGroup.getId(), true);
}

    @Transactional
    public void deleteProject(Long projectId, String username) {
        User user = getUserOrThrow(username);
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("Project not found"));

        requireLeader(project.getWorkGroup(), user);

        projectRepository.delete(project);
    }
    @Transactional
public ProjectCapsuleResponse renameProject(Long projectId, UpdateProjectRequest request, String username) {
    User user = getUserOrThrow(username);
    Project project = projectRepository.findById(projectId)
            .orElseThrow(() -> new NotFoundException("Project not found"));

    requireLeader(project.getWorkGroup(), user);

    project.setName(request.name());

    try {
        projectRepository.save(project);
    } catch (DataIntegrityViolationException e) {
        throw new ConflictException(
                "A project with that name already exists in this group");
    }

    return new ProjectCapsuleResponse(project.getId(), project.getName(), project.getWorkGroup().getId(), true);
}

    private void requireLeader(WorkGroup workGroup, User user) {
        if (!workGroup.isLeader(user.getId())) {
            throw new ForbiddenOperationException("Only the group leader can do this");
        }
    }

    private User getUserOrThrow(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }

    /**
     * Single source of truth for "can this user touch this project?": the user must be a
     * current member of the project's work group. Every REST and WebSocket service should
     * go through one of these two overloads.
     */
    public Project getProjectAndVerifyMembership(Long projectId, String username) {
        return getProjectAndVerifyMembership(projectId, getUserOrThrow(username).getId());
    }

    @Transactional(readOnly = true)
    public Project getProjectAndVerifyMembership(Long projectId, Long userId) {
        if (projectId == null) {
            throw new NotFoundException("Project not found");
        }
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new NotFoundException("Project not found"));
        if (!project.getWorkGroup().hasMember(userId)) {
            // Hide existence: a non-member gets the same 404 as a project that does not exist,
            // matching the public API (Access.projectById) so project ids cannot be probed.
            throw new NotFoundException("Project not found");
        }
        return project;
    }

    @Transactional(readOnly = true)
    public ProjectCapsuleResponse getProject(Long projectId, String username) {
        Project project = getProjectAndVerifyMembership(projectId, username);
        return new ProjectCapsuleResponse(project.getId(), project.getName(), project.getWorkGroup().getId(), true);

    }

    @Transactional(readOnly = true)
    public ProjectDetailsResponse getProjectDetails(Long projectId, String username) {
        Project project = getProjectAndVerifyMembership(projectId, username);
        List<ProjectMemberResponse> members = projectMemberService.getMembers(projectId);



        return new ProjectDetailsResponse(project.getId(), project.getName(), project.getWorkGroup().getId(), true, members);

    }

    private void createDefaultColumns(Project project) {
        String[] defaults = { "TO-DO", "IN PROGRESS", "DONE" };
        for (int i = 0; i < defaults.length; i++) {
            DashboardColumn column = new DashboardColumn();
            column.setName(defaults[i]);
            column.setPosition(i);
            column.setProject(project);
            dashboardColumnRepository.save(column);
        }
    }
}