package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/** A third-party application a user authorized through OAuth. */
@Entity
@Table(name = "oauth_grants", indexes = @Index(columnList = "userId"))
public class OAuthGrant {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long userId;
    public String appName;
    public String clientId;
    @Column(length = 1000) public String scopes;
    public Instant createdAt = Instant.now();
    public Instant lastUsedAt;
    public Instant revokedAt;
}
