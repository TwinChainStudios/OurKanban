package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.TrashItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TrashRepo extends JpaRepository<TrashItem, Long> {
    List<TrashItem> findByProjectIdOrderByIdDesc(Long projectId);
    Optional<TrashItem> findFirstByTypeAndOriginalIdOrderByIdDesc(String type, Long originalId);
    @Modifying @Query("delete from TrashItem t where t.expiresAt < :now") int purge(@Param("now") Instant now);
}
