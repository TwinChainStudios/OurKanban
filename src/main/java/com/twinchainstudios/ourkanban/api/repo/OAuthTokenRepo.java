package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.OAuthToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Optional;

public interface OAuthTokenRepo extends JpaRepository<OAuthToken, Long> {
    Optional<OAuthToken> findByTokenHash(String h);
    @Modifying @Query("delete from OAuthToken t where t.expiresAt < :before") int purge(@Param("before") Instant before);
}
