package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/** A single-use authorization code, waiting to be exchanged for tokens. */
@Entity
@Table(name = "oauth_codes")
public class OAuthCode {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(unique = true, length = 64) public String codeHash;
    public Long grantId;
    @Column(length = 1000) public String redirectUri;
    @Column(length = 128) public String codeChallenge;
    public Instant expiresAt;
    public Instant usedAt;
}
