package com.twinchainstudios.ourkanban.model.domain;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * When a row was created and last changed, whoever did it (web app, WebSocket or API).
 * Null on rows older than these columns whose dates were never recorded.
 */
@MappedSuperclass
public abstract class Timestamped {

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
