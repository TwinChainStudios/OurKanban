package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "api_keys", indexes = @Index(columnList = "userId"))
public class ApiKey {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long userId;
    public String name;
    public String prefix;
    @Column(unique = true, length = 64) public String secretHash;
    @Column(length = 64) public String previousSecretHash;
    public Instant previousSecretExpiresAt;
    @Column(length = 1000) public String scopes;
    @Column(length = 2000) public String projectIds;
    @Column(length = 2000) public String workGroupIds;
    @Column(length = 1000) public String ipAllowlist;
    public Instant expiresAt;
    public Instant lastUsedAt;
    public String lastUsedIp;
    public Instant revokedAt;
    public Instant createdAt = Instant.now();
    public Instant updatedAt = Instant.now();
}
