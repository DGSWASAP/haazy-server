package com.haazy.org.backend.notification.entity;

import com.haazy.org.backend.notification.entity.PushTypes.DeliveryState;

import jakarta.persistence.*;

import lombok.*;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

@Entity
@Table(
        name = "push_deliveries",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_push_delivery_device",
                        columnNames = {"notification_id", "device_id"}),
        indexes = @Index(name = "idx_push_delivery_due", columnList = "state,next_attempt_at,id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PushDelivery {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "notification_id",
            nullable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_push_delivery_notification"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Notification notification;

    // Deliberately no device FK: logout may remove credentials while queued work is audited as
    // SKIPPED.
    @Column(name = "device_id", nullable = false, updatable = false)
    private Long deviceId;

    @Column(name = "binding_version", nullable = false, updatable = false)
    private long bindingVersion;

    @Column(name = "account_epoch", nullable = false, updatable = false)
    private long accountEpoch;

    @Column(name = "device_epoch", nullable = false, updatable = false)
    private long deviceEpoch;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private DeliveryState state = DeliveryState.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "claim_id", length = 36)
    private String claimId;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "last_error", length = 64)
    private String lastError;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    public PushDelivery(Notification event, PushDevice device, long accountEpoch, Instant now) {
        notification = event;
        deviceId = device.getId();
        bindingVersion = device.getBindingVersion();
        this.accountEpoch = accountEpoch;
        deviceEpoch = device.getSwitches().epoch(event.getKind().category());
        nextAttemptAt = now;
    }

    public void claim(String claim, Instant until) {
        state = DeliveryState.SENDING;
        claimId = claim;
        leaseUntil = until;
        attempts++;
    }

    public void finish(DeliveryState state, String code, Instant now, Instant next) {
        this.state = state;
        lastError = code;
        claimId = null;
        leaseUntil = null;
        if (state == DeliveryState.ACCEPTED) acceptedAt = now;
        if (next != null) nextAttemptAt = next;
    }
}
