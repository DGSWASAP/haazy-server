package com.haazy.org.backend.point.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Kept independently of the user/ledger lifecycle to prevent another signup award. */
@Entity
@Table(name = "signup_point_grants")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SignupPointGrant {

    public enum State { PAID, HISTORY_UNKNOWN }

    @Id
    @Column(name = "email_hash", length = 64, nullable = false, updatable = false)
    private String emailHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private State state;

    // Intentionally no foreign keys: deleting a user must not clear the award history.
    @Column(name = "original_user_id", nullable = false, updatable = false)
    private Long originalUserId;

    @Column(name = "point_transaction_id", updatable = false)
    private Long pointTransactionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "awarded_at", updatable = false)
    private LocalDateTime awardedAt;

    public static SignupPointGrant paid(String emailHash, Long userId, Long transactionId, LocalDateTime now) {
        var grant = historyUnknown(emailHash, userId, now);
        grant.state = State.PAID;
        grant.pointTransactionId = transactionId;
        grant.awardedAt = now;
        return grant;
    }

    public static SignupPointGrant historyUnknown(String emailHash, Long userId, LocalDateTime now) {
        var grant = new SignupPointGrant();
        grant.emailHash = emailHash;
        grant.state = State.HISTORY_UNKNOWN;
        grant.originalUserId = userId;
        grant.createdAt = now;
        return grant;
    }
}
