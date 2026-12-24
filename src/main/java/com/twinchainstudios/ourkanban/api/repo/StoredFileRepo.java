package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.StoredFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StoredFileRepo extends JpaRepository<StoredFile, Long> {
    List<StoredFile> findByProjectIdOrderByIdDesc(Long projectId);
    List<StoredFile> findByExpiresAtBefore(Instant now);
    List<StoredFile> findByOwnerUserIdAndExpiresAtNotNullOrderByIdDesc(Long ownerUserId);
}
