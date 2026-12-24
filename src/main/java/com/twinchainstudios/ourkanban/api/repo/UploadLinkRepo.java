package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.UploadLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Optional;

public interface UploadLinkRepo extends JpaRepository<UploadLink, Long> {
    Optional<UploadLink> findByTokenHash(String hash);
    /** 1 for the first caller, 0 for anyone after it. */
    @Modifying @Query("update UploadLink l set l.usedAt = :now where l.id = :id and l.usedAt is null") int claim(@Param("id") Long id, @Param("now") Instant now);
    @Modifying @Query("delete from UploadLink l where l.expiresAt < :before") int purge(@Param("before") Instant before);
}
