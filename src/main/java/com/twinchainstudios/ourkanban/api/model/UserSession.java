package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/** A browser session, recorded the first time a session token is seen. */
@Entity
@Table(name = "user_sessions", indexes = @Index(columnList = "userId"))
public class UserSession {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long userId;
    @Column(unique = true, length = 64) public String tokenHash;
    public int tokenVersion;
    public Instant firstSeenAt = Instant.now();
    public Instant lastSeenAt = Instant.now();
    public String ip;
    @Column(length = 500) public String userAgent;
}
