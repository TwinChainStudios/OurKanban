package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.ApiRequestLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ApiRequestLogRepo extends JpaRepository<ApiRequestLog, Long> {
    List<ApiRequestLog> findByApiKeyIdAndAtBetweenOrderByAtDesc(Long keyId, Instant from, Instant to);
    @Modifying @Query("delete from ApiRequestLog l where l.at < :before") int purge(@Param("before") Instant before);
}
