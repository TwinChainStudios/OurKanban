package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.Comment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CommentRepo extends JpaRepository<Comment, Long> {
    List<Comment> findByTaskIdOrderByIdAsc(Long taskId);
    List<Comment> findByProjectId(Long projectId);
    long countByTaskId(Long taskId);
    @Query("select c.taskId, count(c) from Comment c where c.taskId in :ids group by c.taskId") List<Object[]> countByTasks(@Param("ids") Collection<Long> ids);
}
