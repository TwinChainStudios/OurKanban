package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "announcements", indexes = @Index(columnList = "project_id"))
public class Announcement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "project_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Project projectRef;
    @Column(name = "project_id") public Long projectId;
    public Long authorMemberId;
    @Column(length = 5000) public String text;
    @Column(length = 2000) public String roleIds;
    @Column(length = 2000) public String memberIds;
    public String channels;
    public Instant createdAt = Instant.now();
}
