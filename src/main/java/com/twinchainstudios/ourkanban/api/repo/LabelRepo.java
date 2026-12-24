package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.Label;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LabelRepo extends JpaRepository<Label, Long> {
    List<Label> findByProjectIdOrderByName(Long projectId);
    List<Label> findByProjectIdInOrderByName(Collection<Long> projectIds);
}
