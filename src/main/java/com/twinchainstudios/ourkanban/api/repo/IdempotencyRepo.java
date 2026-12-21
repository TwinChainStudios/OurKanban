package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.IdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface IdempotencyRepo extends JpaRepository<IdempotencyRecord, Long> {
    Optional<IdempotencyRecord> findByUserIdAndIdemKey(Long userId, String key);
    @Modifying @Query("delete from IdempotencyRecord r where r.createdAt < :before") int purge(@Param("before") Instant before);
}
