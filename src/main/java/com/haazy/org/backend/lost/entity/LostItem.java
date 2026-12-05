package com.haazy.org.backend.lost.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "lost_items", indexes = @Index(name = "idx_lost_items_created_id", columnList = "created_at,id"))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class LostItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long authorId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", nullable = false, length = 20)
    private LostItemType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LostItemStatus status;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(nullable = false, length = 255)
    private String location;

    @Column(name = "occurred_date", nullable = false)
    private LocalDate occurredDate;

    @Column(name = "occurred_time")
    private LocalTime occurredTime;

    @Column(length = 1000)
    private String characteristics;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        if (status == null) {
            status = LostItemStatus.initialFor(type);
        }
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    public void complete(LocalDateTime now) {
        if (status != LostItemStatus.COMPLETED) {
            status = LostItemStatus.COMPLETED;
            completedAt = now.truncatedTo(ChronoUnit.MICROS);
        }
    }

    public void update(
            LostItemType type,
            Long categoryId,
            String title,
            String content,
            String location,
            LocalDate occurredDate,
            LocalTime occurredTime,
            String characteristics
    ) {
        if (this.type != type && (status == LostItemStatus.SEARCHING || status == LostItemStatus.KEEPING)) {
            status = LostItemStatus.initialFor(type);
        }
        this.type = type;
        this.categoryId = categoryId;
        this.title = title;
        this.content = content;
        this.location = location;
        this.occurredDate = occurredDate;
        this.occurredTime = occurredTime;
        this.characteristics = characteristics;
    }

}
