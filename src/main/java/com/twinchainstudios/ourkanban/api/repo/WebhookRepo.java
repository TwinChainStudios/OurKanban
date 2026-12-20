package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.Webhook;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WebhookRepo extends JpaRepository<Webhook, Long> {
    List<Webhook> findByUserIdOrderByIdDesc(Long userId);
    List<Webhook> findByActiveTrue();
}
