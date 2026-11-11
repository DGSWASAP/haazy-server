package com.haazy.org.backend.notification.repository;

import com.haazy.org.backend.notification.entity.Notification;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    Optional<Notification> findByEventKeyAndRecipientId(String eventKey, Long recipientId);

    @Modifying
    @Query("delete from Notification n where n.expiresAt < :cutoff")
    int deleteOld(@Param("cutoff") Instant cutoff);
}
