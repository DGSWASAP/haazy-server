package com.haazy.org.backend.notification.repository;

import com.haazy.org.backend.notification.entity.Notification;
import com.haazy.org.backend.notification.entity.Notification.InvitationStatus;
import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    Optional<Notification> findByEventKeyAndRecipientId(String eventKey, Long recipientId);

    Optional<InvitationLocation> findByIdAndRecipientIdAndInvitationStatusIsNotNull(Long id, Long recipientId);

    interface InvitationLocation {
        Long getContextId();
        Long getActorId();
        InvitationStatus getInvitationStatus();
    }

    Optional<Notification> findFirstByContextIdAndActorIdAndRecipientIdAndInvitationStatusAndExpiresAtAfter(
            Long contextId, Long actorId, Long recipientId, InvitationStatus status, Instant now);

    List<Notification> findByContextIdAndInvitationStatusAndExpiresAtAfter(
            Long contextId, InvitationStatus status, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from Notification n where n.id = :id and n.recipientId = :recipientId and n.invitationStatus is not null")
    Optional<Notification> lockInvitation(Long id, Long recipientId);

    @Modifying
    @Query("update Notification n set n.readAt = :now where n.id = :id and n.recipientId = :recipientId and n.readAt is null")
    int markRead(Long id, Long recipientId, Instant now);

    @Modifying
    @Query("delete from Notification n where n.expiresAt < :cutoff")
    int deleteOld(@Param("cutoff") Instant cutoff);
}
