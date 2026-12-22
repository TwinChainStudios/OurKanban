package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * An application that registered itself (RFC 7591). Clients identified by a metadata
 * document URL are not stored. All clients are public: they have no secret.
 */
@Entity
@Table(name = "oauth_clients")
public class OAuthClient {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(unique = true, length = 100) public String clientId;
    public String name;
    /** One per line. */
    @Column(columnDefinition = "TEXT") public String redirectUris;
    public Instant createdAt = Instant.now();
    public Instant lastUsedAt;
}
