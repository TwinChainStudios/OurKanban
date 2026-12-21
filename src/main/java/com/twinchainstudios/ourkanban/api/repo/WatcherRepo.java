package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.TaskWatcher;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WatcherRepo extends JpaRepository<TaskWatcher, Long> {
    List<TaskWatcher> findByTaskId(Long taskId);
    Optional<TaskWatcher> findByTaskIdAndUserId(Long t, Long u);
}
