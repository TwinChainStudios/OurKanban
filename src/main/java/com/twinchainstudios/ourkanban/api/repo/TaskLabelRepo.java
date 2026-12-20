package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.TaskLabel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TaskLabelRepo extends JpaRepository<TaskLabel, Long> {
    List<TaskLabel> findByTaskIdIn(Collection<Long> taskIds);
    List<TaskLabel> findByTaskId(Long taskId);
    @Modifying @Query("delete from TaskLabel t where t.taskId = :taskId") int deleteByTask(@Param("taskId") Long taskId);
    @Modifying @Query("delete from TaskLabel t where t.labelId = :labelId") int deleteByLabel(@Param("labelId") Long labelId);
}
