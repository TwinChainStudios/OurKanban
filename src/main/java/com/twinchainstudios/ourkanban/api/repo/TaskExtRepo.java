package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.TaskExt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TaskExtRepo extends JpaRepository<TaskExt, Long> {
    List<TaskExt> findByProjectId(Long projectId);
    List<TaskExt> findByTaskIdIn(Collection<Long> ids);
    Optional<TaskExt> findByProjectIdAndNumber(Long projectId, Long number);
}
