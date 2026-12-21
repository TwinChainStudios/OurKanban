package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.ActivityEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ActivityRepo extends JpaRepository<ActivityEntry, Long> {
    @Query("select a from ActivityEntry a where (:projectId is null or a.projectId = :projectId) and (:workGroupId is null or a.workGroupId = :workGroupId) and (:userId is null or a.userId = :userId) and (:subjectId is null or a.subjectId = :subjectId) and (:source is null or a.source = :source) and (:apiKeyId is null or a.apiKeyId = :apiKeyId) and (:from is null or a.occurredAt >= :from) and (:to is null or a.occurredAt <= :to) and (:beforeId is null or a.id < :beforeId) order by a.id desc") List<ActivityEntry> search(@Param("projectId") Long projectId, @Param("workGroupId") Long workGroupId, @Param("userId") Long userId, @Param("subjectId") String subjectId, @Param("source") String source, @Param("apiKeyId") Long apiKeyId, @Param("from") Instant from, @Param("to") Instant to, @Param("beforeId") Long beforeId, org.springframework.data.domain.Pageable page);
    List<ActivityEntry> findByIdGreaterThanAndProjectIdInOrderByIdAsc(Long afterId, Collection<Long> projectIds);
    @Modifying @Query("delete from ActivityEntry a where a.occurredAt < :before") int purge(@Param("before") Instant before);
}
