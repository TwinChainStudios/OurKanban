package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.OAuthGrant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OAuthGrantRepo extends JpaRepository<OAuthGrant, Long> {
    List<OAuthGrant> findByUserIdAndRevokedAtIsNullOrderByIdDesc(Long userId);
    @Modifying @Query("update OAuthGrant g set g.lastUsedAt = :now where g.id = :id") int touch(@Param("id") Long id, @Param("now") Instant now);
    @Modifying @Query("update OAuthGrant g set g.revokedAt = :now where g.userId = :userId and g.revokedAt is null") int revokeAll(@Param("userId") Long userId, @Param("now") Instant now);
    /** Ends grants that can no longer be used because every token has expired. */
    @Modifying @Query("update OAuthGrant g set g.revokedAt = :now where g.revokedAt is null and g.createdAt < :before and not exists (select t.id from OAuthToken t where t.grantId = g.id)") int endDead(@Param("before") Instant before, @Param("now") Instant now);
}
