package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/** One API call made with an API key; kept 30 days for usage statistics. */
@Entity
@Table(name = "api_request_log", indexes = @Index(columnList = "apiKeyId,at"))
public class ApiRequestLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long apiKeyId;
    public Instant at = Instant.now();
    public String method;
    @Column(length = 500) public String path;
    public int status;
    public long durationMs;
}
