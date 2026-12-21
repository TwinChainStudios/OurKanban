package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Per-user settings that the core User entity does not hold. */
@Entity
@Table(name = "user_preferences")
public class UserPreferences {
    @Id public Long userId;
    public String locale;
    public String timeZone;
    @Lob @Column(columnDefinition = "TEXT") public String preferences;
    public Instant deletionScheduledAt;
    public Instant updatedAt = Instant.now();
}
