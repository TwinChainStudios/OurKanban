package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

/** A deleted task, event, blackboard or blackboard element, restorable for 30 days. */
@Entity
@Table(name = "trash_items", indexes = {@Index(columnList = "project_id"), @Index(columnList = "type,originalId")})
public class TrashItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "project_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Project projectRef;
    @Column(name = "project_id") public Long projectId;
    public String type;
    public Long originalId;
    @Column(length = 500) public String label;
    @Lob @Column(columnDefinition = "LONGTEXT") public String snapshot;
    public Long deletedByUserId;
    public Instant deletedAt = Instant.now();
    public Instant expiresAt;
}
