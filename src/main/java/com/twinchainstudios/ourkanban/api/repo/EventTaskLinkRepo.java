package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.EventTaskLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface EventTaskLinkRepo extends JpaRepository<EventTaskLink, Long> {
    List<EventTaskLink> findByEventIdIn(Collection<Long> ids);
    List<EventTaskLink> findByTaskId(Long taskId);
    @Modifying @Query("delete from EventTaskLink a where a.eventId = :eventId") int deleteByEvent(@Param("eventId") Long eventId);
}
