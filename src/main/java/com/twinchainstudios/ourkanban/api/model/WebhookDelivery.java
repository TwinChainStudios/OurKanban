package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "webhook_deliveries", indexes = {@Index(columnList = "webhook_id,createdAt"), @Index(columnList = "status,nextAttemptAt")})
public class WebhookDelivery {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "webhook_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Webhook webhookRef;
    @Column(name = "webhook_id") public Long webhookId;
    public Long activityId;
    public String event;
    @Lob @Column(columnDefinition = "TEXT") public String payload;
    public String status = "PENDING";
    public int attempts;
    public Instant nextAttemptAt = Instant.now();
    public Integer responseStatus;
    @Column(length = 2000) public String responseBody;
    public Instant createdAt = Instant.now();
    public Instant lastAttemptAt;
}
