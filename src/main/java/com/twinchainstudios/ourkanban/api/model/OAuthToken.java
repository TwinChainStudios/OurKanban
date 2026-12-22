package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/** An access or refresh token of a grant. Only the hash is stored. */
@Entity
@Table(name = "oauth_tokens", indexes = @Index(columnList = "grantId"))
public class OAuthToken {
    public static final String ACCESS_PREFIX = "okat_";
    public static final String REFRESH_PREFIX = "okrt_";

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long grantId;
    public boolean refresh;
    @Column(unique = true, length = 64) public String tokenHash;
    public Instant expiresAt;
    /** When a refresh token was exchanged for a new one. */
    public Instant usedAt;
    public Instant createdAt = Instant.now();
}
