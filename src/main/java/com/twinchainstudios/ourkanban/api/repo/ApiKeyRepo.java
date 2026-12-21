package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.ApiKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ApiKeyRepo extends JpaRepository<ApiKey, Long> {
    Optional<ApiKey> findBySecretHash(String h);
    Optional<ApiKey> findByPreviousSecretHash(String h);
    List<ApiKey> findByUserIdAndRevokedAtIsNullOrderByIdDesc(Long userId);
}
