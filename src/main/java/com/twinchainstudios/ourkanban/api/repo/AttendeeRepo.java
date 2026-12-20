package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.EventAttendee;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AttendeeRepo extends JpaRepository<EventAttendee, Long> {
    List<EventAttendee> findByEventIdIn(Collection<Long> ids);
    List<EventAttendee> findByEventId(Long eventId);
    Optional<EventAttendee> findByEventIdAndMemberId(Long e, Long m);
    @Modifying @Query("delete from EventAttendee a where a.eventId = :eventId") int deleteByEvent(@Param("eventId") Long eventId);
}
