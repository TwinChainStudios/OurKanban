package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.WebhookDelivery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DeliveryRepo extends JpaRepository<WebhookDelivery, Long> {
    List<WebhookDelivery> findByWebhookIdOrderByIdDesc(Long webhookId);
    List<WebhookDelivery> findTop50ByStatusAndNextAttemptAtBeforeOrderByIdAsc(String status, Instant t);
}
