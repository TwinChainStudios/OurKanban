package com.twinchainstudios.ourkanban.repository.domain;

import com.twinchainstudios.ourkanban.model.domain.Task;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TaskRepository extends JpaRepository<Task, Long> {
    List<Task> findByProjectId(Long projectId);

    /** With everything a TaskDto needs, so that many tasks don't take a query each. */
    @Query("""
            select t from Task t left join fetch t.column
            left join fetch t.assignee a left join fetch a.user
            left join fetch t.author w left join fetch w.user
            where t.project.id in :projectIds""")
    List<Task> findWithPeopleByProjectIdIn(@Param("projectIds") Collection<Long> projectIds);

    @Query("select t.id from Task t where t.project.id in :projectIds")
    List<Long> findIdsByProjectIdIn(@Param("projectIds") Collection<Long> projectIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Task t where t.id = :id")
    Optional<Task> findByIdForUpdate(@Param("id") Long id);
}