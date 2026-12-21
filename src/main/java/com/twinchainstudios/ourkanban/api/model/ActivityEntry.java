package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Immutable audit record of one change, whatever channel it came from. */
@Entity
@Table(name = "activity_entries", indexes = {
        @Index(columnList = "projectId,occurredAt"),
        @Index(columnList = "workGroupId,occurredAt"),
        @Index(columnList = "userId,occurredAt"),
        @Index(columnList = "subjectId")})
public class ActivityEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public String event;
    public Instant occurredAt = Instant.now();
    public String actorType;
    public Long userId;
    public String username;
    public Long apiKeyId;
    public Long appId;
    public String agent;
    @Column(length = 500) public String agentReason;
    public String source;
    public Long workGroupId;
    public Long projectId;
    public String subjectType;
    public String subjectId;
    @Column(length = 500) public String subjectLabel;
    @Lob @Column(columnDefinition = "TEXT") public String changes;
    @Lob @Column(columnDefinition = "TEXT") public String data;
    public String requestId;
    public String ip;
    @Column(length = 500) public String userAgent;
}
