package com.twinchainstudios.ourkanban.service.domain;

import com.twinchainstudios.ourkanban.dto.domain.groups.CreateWorkGroupRequest;
import com.twinchainstudios.ourkanban.dto.domain.groups.MemberResponse;
import com.twinchainstudios.ourkanban.dto.domain.groups.ProjectCapsuleResponse;
import com.twinchainstudios.ourkanban.dto.domain.groups.WorkGroupResponse;
import com.twinchainstudios.ourkanban.exception.*;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.auth.WorkGroupJoinRequestRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
public class WorkGroupService {

    private final WorkGroupRepository workGroupRepository;
    private final UserRepository userRepository;
    private final ProjectMemberService projectMemberService;
    private final WorkGroupJoinRequestRepository joinRequestRepository;
    private final ProjectMemberRepository projectMembers;

    public WorkGroupService(WorkGroupRepository workGroupRepository, UserRepository userRepository, ProjectMemberService projectMemberService,
            WorkGroupJoinRequestRepository joinRequestRepository, ProjectMemberRepository projectMembers) {
        this.workGroupRepository = workGroupRepository;
        this.userRepository = userRepository;
        this.projectMemberService = projectMemberService;
        this.joinRequestRepository = joinRequestRepository;
        this.projectMembers = projectMembers;
    }

    @Transactional(readOnly = true)
    public List<WorkGroupResponse> getWorkGroupsForUser(String username) {
        User user = getUserOrThrow(username);
        return workGroupRepository.findByUsers_Id(user.getId())
                .stream()
                .map(wg -> toResponse(wg, user))
                .toList();
    }

    @Transactional
    public WorkGroupResponse createWorkGroup(CreateWorkGroupRequest request, String username) {
        User user = getUserOrThrow(username);

        WorkGroup workGroup = new WorkGroup();
        workGroup.setName(request.name());
        workGroup.setLeader(user);
        workGroup.getUsers().add(user);

        workGroupRepository.save(workGroup);
        return toResponse(workGroup, user);
    }

    /** When the last member leaves, the group is deleted, which is refused while it has projects. */
    @Transactional
    public void leaveWorkGroup(Long workGroupId, String username) {
        User user = getUserOrThrow(username);
        WorkGroup workGroup = workGroupRepository.findById(workGroupId)
                .orElseThrow(() -> new NotFoundException("Group not found"));

        boolean wasMember = workGroup.getUsers().removeIf(u -> u.getId().equals(user.getId()));
        if (!wasMember) {
            throw new ForbiddenOperationException("You are not a member of this group");
        }

        if (workGroup.getUsers().isEmpty()) {
            // Deleting the group would delete its projects with it.
            if (!workGroup.getProjects().isEmpty()) {
                throw new ConflictException(
                        "You are the only member of this group and it still has projects. Delete them or invite someone before leaving.");
            }
            joinRequestRepository.deleteAll(joinRequestRepository.findByWorkGroup(workGroup));
            workGroupRepository.delete(workGroup);
            return;
        }

        if (workGroup.isLeader(user.getId())) {
            User newLeader = workGroup.getUsers().iterator().next();
            workGroup.setLeader(newLeader);
        }

        workGroupRepository.save(workGroup);
    }

///Version con aceptar ivitacion
    @Transactional
    public void addMember(WorkGroup workGroup, User newMember) {

        if (workGroup.hasMember(newMember.getId())) {
            throw new ConflictException("User is already a member of this group");
        }

        workGroup.getUsers().add(newMember);

        projectMemberService.addUserToAllProjects(workGroup, newMember);
        workGroupRepository.save(workGroup);

        return;
    }

    @Transactional
    public WorkGroupResponse removeMember(Long workGroupId, Long memberUserId, String requesterUsername) {
        User requester = getUserOrThrow(requesterUsername);
        WorkGroup workGroup = workGroupRepository.findById(workGroupId)
                .orElseThrow(() -> new NotFoundException("Group not found"));

        requireLeader(workGroup, requester);

        if (workGroup.isLeader(memberUserId)) {
            throw new ForbiddenOperationException(
                    "The leader cannot be removed. Transfer leadership or leave the group instead.");
        }

        boolean wasMember = workGroup.getUsers().removeIf(u -> u.getId().equals(memberUserId));
        if (!wasMember) {
            throw new ForbiddenOperationException("That user is not a member of this group");
        }

        workGroupRepository.save(workGroup);
        return toResponse(workGroup, requester);
    }

    public void requireLeader(WorkGroup workGroup, User user) {
        if (!workGroup.isLeader(user.getId())) {
            throw new ForbiddenOperationException("Only the group leader can do this");
        }
    }

    private User getUserOrThrow(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    private WorkGroupResponse toResponse(WorkGroup wg, User currentUser) {
        Set<Long> withTemporaryNames = projectMembers.findProjectIdsWithTemporaryNames(wg.getId());
        List<ProjectCapsuleResponse> projects = wg.getProjects().stream()
                .map(p -> new ProjectCapsuleResponse(p.getId(), p.getName(), wg.getId(), true, withTemporaryNames.contains(p.getId())))
                .toList();

        List<MemberResponse> members = wg.getUsers().stream()
                .map(u -> new MemberResponse(u.getId(), u.getUsername(), u.getProfilePicture()))
                .toList();

        return new WorkGroupResponse(
                wg.getId(),
                wg.getName(),
                wg.getLeader().getUsername(),
                wg.isLeader(currentUser.getId()),
                projects,
                members);
    }
}