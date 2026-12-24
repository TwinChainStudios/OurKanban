package com.twinchainstudios.ourkanban.repository.domain;

import com.twinchainstudios.ourkanban.model.domain.TaskDrawer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TaskDrawerRepository extends JpaRepository<TaskDrawer, Long> {
    List<TaskDrawer> findByProjectIdOrderByPositionAscIdAsc(Long projectId);
    List<TaskDrawer> findByProjectIdInOrderByPositionAscIdAsc(Collection<Long> projectIds);
    Optional<TaskDrawer> findByIdAndProjectId(Long id, Long projectId);
}
