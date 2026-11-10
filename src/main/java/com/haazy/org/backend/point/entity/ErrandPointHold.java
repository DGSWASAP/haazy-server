package com.haazy.org.backend.point.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "errand_point_holds", uniqueConstraints =
        @UniqueConstraint(name = "uk_point_hold_errand", columnNames = "errand_id"), indexes = {
        @Index(name = "idx_point_hold_requester_state", columnList = "requester_id,state"),
        @Index(name = "idx_point_hold_performer_state", columnList = "performer_id,state")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ErrandPointHold {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    // Numeric references intentionally survive deletion of an unstarted errand.
    @Column(name = "errand_id", nullable = false, updatable = false)
    private Long errandId;
    @Column(name = "requester_id", nullable = false, updatable = false)
    private Long requesterId;
    @Column(name = "performer_id")
    private Long performerId;
    @Column(nullable = false)
    private long amount;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16)
    private PointHoldState state;
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public ErrandPointHold(Long errandId, Long requesterId, long amount) {
        this.errandId = errandId;
        this.requesterId = requesterId;
        this.amount = amount;
        this.state = PointHoldState.RESERVED;
        this.createdAt = now();
        this.updatedAt = createdAt;
    }

    public void changeAmount(long amount) { this.amount = amount; }
    public void assign(Long performerId) { this.performerId = performerId; }
    public void settle() { state = PointHoldState.SETTLED; }
    public void release() { state = PointHoldState.RELEASED; }
    @PreUpdate void onUpdate() { updatedAt = now(); }
    private static LocalDateTime now() { return LocalDateTime.now().truncatedTo(ChronoUnit.MICROS); }
}
