package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "webhooks", indexes = @Index(columnList = "userId"))
public class Webhook {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long userId;
    @Column(length = 2000) public String url;
    @Column(length = 2000) public String events;
    @Column(length = 2000) public String projectIds;
    @Column(length = 1000) public String description;
    public String secret;
    public boolean active = true;
    public int consecutiveFailures;
    public Instant disabledAt;
    public Integer lastStatus;
    public Instant lastDeliveryAt;
    public Instant createdAt = Instant.now();
    public Instant updatedAt = Instant.now();
}
