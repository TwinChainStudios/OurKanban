package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.Event;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "event_ext")
public class EventExt {
    @Id public Long eventId;
    @OneToOne(fetch = FetchType.LAZY) @MapsId @JoinColumn(name = "event_id")
    @OnDelete(action = OnDeleteAction.CASCADE) public Event event;
    public String title;
    @Lob @Column(columnDefinition = "TEXT") public String description;
    public Instant endsAt;
    public boolean allDay;
    @Column(length = 1000) public String location;
    @Column(length = 500) public String recurrence;
    @Column(length = 2000) public String exdates;
    public long revision;
    public Instant createdAt = Instant.now();
    public Instant updatedAt = Instant.now();
}
