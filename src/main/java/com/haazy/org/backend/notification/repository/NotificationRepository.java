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

    // A withdrawn account can remain in the room's historical member map.
    // Keep the native inbox query in sync with these pending-only conditions.
    String CURRENT_PENDING = """
            n.invitationStatus = PENDING and n.expiresAt > :now
            and exists (select 1 from User sender where sender.id = n.actorId and sender.withdrawnAt is null)
            and exists (select 1 from User recipient where recipient.id = n.recipientId and recipient.withdrawnAt is null)
            and exists (select 1 from ChatRoom room join room.members m
                        where room.id = n.contextId and key(m) = n.actorId)
            """;

    // A completed invitation remains readable and its original decision can be retried.
    @Query("""
            select n.contextId as contextId, n.actorId as actorId, n.invitationStatus as invitationStatus
            from Notification n where n.id = :id and n.recipientId = :recipientId
            and (n.invitationStatus <> PENDING or (
            """ + CURRENT_PENDING + "))")
    Optional<InvitationLocation> findInvitation(@Param("id") Long id, @Param("recipientId") Long recipientId,
                                                @Param("now") Instant now);

    interface InvitationLocation {
        Long getContextId();
        Long getActorId();
        InvitationStatus getInvitationStatus();
    }

    @Query("""
            select n from Notification n where n.contextId = :roomId
            and (:recipientId is null or n.recipientId = :recipientId) and
            """ + CURRENT_PENDING + " order by n.id")
    List<Notification> findPendingInvitations(@Param("roomId") Long roomId, @Param("recipientId") Long recipientId,
                                               @Param("now") Instant now);

    @Query("select count(n) > 0 from Notification n where n.id = :id and " + CURRENT_PENDING)
    boolean isPendingInvitation(@Param("id") Long id, @Param("now") Instant now);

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
