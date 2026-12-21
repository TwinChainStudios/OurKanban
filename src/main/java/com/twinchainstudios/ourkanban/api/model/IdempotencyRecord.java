package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "idempotency_records", uniqueConstraints = @UniqueConstraint(columnNames = {"userId", "idemKey"}))
public class IdempotencyRecord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long userId;
    @Column(length = 255) public String idemKey;
    public String method;
    @Column(length = 500) public String path;
    @Column(length = 64) public String bodyHash;
    public boolean completed;
    public int status;
    public String contentType;
    @Lob @Column(columnDefinition = "LONGTEXT") public String responseBody;
    public Instant createdAt = Instant.now();
}
