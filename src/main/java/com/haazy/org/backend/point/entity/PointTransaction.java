package com.haazy.org.backend.point.entity;

import com.haazy.org.backend.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "point_transactions", indexes =
        @Index(name = "idx_point_transactions_user_created", columnList = "user_id,created_at,id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PointTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(nullable = false, length = 255, updatable = false)
    private String description;

    @Column(name = "reference_key", unique = true, length = 100, updatable = false)
    private String referenceKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public PointTransaction(User user, long amount, String description, LocalDateTime createdAt) {
        this(user, amount, description, createdAt, null);
    }

    public PointTransaction(User user, long amount, String description, LocalDateTime createdAt, String referenceKey) {
        if (amount == 0) {
            throw new IllegalArgumentException("Point amount must be nonzero");
        }
        this.user = user;
        this.amount = amount;
        this.description = description;
        this.createdAt = createdAt;
        this.referenceKey = referenceKey;
    }
}
