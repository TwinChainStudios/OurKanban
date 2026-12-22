package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.OAuthCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Optional;

public interface OAuthCodeRepo extends JpaRepository<OAuthCode, Long> {
    Optional<OAuthCode> findByCodeHash(String h);
    /** Returns 1 for the only caller that gets to use the code. */
    @Modifying @Query("update OAuthCode c set c.usedAt = :now where c.id = :id and c.usedAt is null") int claim(@Param("id") Long id, @Param("now") Instant now);
    @Modifying @Query("delete from OAuthCode c where c.expiresAt < :before") int purge(@Param("before") Instant before);
}
