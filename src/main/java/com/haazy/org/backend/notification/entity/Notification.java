package com.haazy.org.backend.notification.entity;

import com.haazy.org.backend.notification.entity.PushTypes.Kind;

import jakarta.persistence.*;

import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "push_notifications",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_push_event_recipient",
                        columnNames = {"event_key", "recipient_id"}),
        indexes = {
            @Index(name = "idx_push_notification_expiry", columnList = "expires_at,id"),
            @Index(name = "idx_push_notification_recipient_created", columnList = "recipient_id,created_at,id"),
            @Index(name = "idx_push_invitation_pending", columnList = "context_id,recipient_id,invitation_status")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, length = 36, updatable = false)
    private String eventId;

    @Column(name = "event_key", nullable = false, length = 160, updatable = false)
    private String eventKey;

    @Column(name = "recipient_id", nullable = false, updatable = false)
    private Long recipientId;

    @Column(name = "actor_id", updatable = false)
    private Long actorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40, updatable = false)
    private Kind kind;

    @Column(name = "context_id", nullable = false, updatable = false)
    private Long contextId;

    @Column(name = "reference_id", updatable = false)
    private Long referenceId;

    @Column(name = "action_id", updatable = false)
    private Long actionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "read_at")
    private Instant readAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "invitation_status", length = 12)
    private InvitationStatus invitationStatus;

    public enum InvitationStatus { PENDING, ACCEPTED, DECLINED }

    public void decide(InvitationStatus status, Instant now) {
        invitationStatus = status;
        if (readAt == null) readAt = now;
    }

    public Notification(
            String key,
            Long recipient,
            Long actor,
            Kind kind,
            Long context,
            Long reference,
            Long action,
            Instant now,
            Instant expires) {
        eventId = UUID.randomUUID().toString();
        eventKey = key;
        recipientId = recipient;
        actorId = actor;
        this.kind = kind;
        if (kind == Kind.CHAT_INVITATION) invitationStatus = InvitationStatus.PENDING;
        contextId = context;
        referenceId = reference;
        actionId = action;
        createdAt = now;
        expiresAt = expires;
    }
}
