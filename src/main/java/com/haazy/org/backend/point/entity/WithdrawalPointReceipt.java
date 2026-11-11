package com.haazy.org.backend.point.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "withdrawal_point_receipts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WithdrawalPointReceipt {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public WithdrawalPointReceipt(Long userId, long amount, LocalDateTime createdAt) {
        this.userId = userId;
        this.amount = amount;
        this.createdAt = createdAt;
    }
}
