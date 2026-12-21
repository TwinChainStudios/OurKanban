package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "event_attendees", uniqueConstraints = @UniqueConstraint(columnNames = {"event_id", "memberId"}))
public class EventAttendee {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "event_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Event eventRef;
    @Column(name = "event_id") public Long eventId;
    public Long memberId;
    public String response = "NEEDS_ACTION";
}
