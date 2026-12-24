package com.twinchainstudios.ourkanban.repository.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.twinchainstudios.ourkanban.model.domain.ProjectMember;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, Long> {
    List<ProjectMember> findByProjectId(Long projectId);
    Optional<ProjectMember> findByProjectIdAndUserId(Long projectId, Long userId);
    boolean existsByProjectIdAndUserId(Long projectId, Long userId);

    @Query("select distinct m.project.id from ProjectMember m where m.user is null and m.project.workGroup.id = :workGroupId")
    Set<Long> findProjectIdsWithTemporaryNames(@Param("workGroupId") Long workGroupId);
}