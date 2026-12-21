package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserSessionRepo extends JpaRepository<UserSession, Long> {
    Optional<UserSession> findByTokenHash(String h);
    List<UserSession> findByUserIdOrderByLastSeenAtDesc(Long userId);
    @Modifying @Query("delete from UserSession s where s.userId = :userId") int deleteByUser(@Param("userId") Long userId);
}
