package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.UserNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface NotificationRepo extends JpaRepository<UserNotification, Long> {
    List<UserNotification> findByUserIdOrderByIdDesc(Long userId);
    @Modifying @Query("update UserNotification n set n.isRead = true where n.userId = :userId and (:projectId is null or n.projectId = :projectId)") int markAllRead(@Param("userId") Long userId, @Param("projectId") Long projectId);
}
