package com.haazy.org.backend.lost.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "lost_item_photos", uniqueConstraints =
        @UniqueConstraint(name = "uk_lost_photo_request", columnNames = {"lost_item_id", "request_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LostItemPhoto {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lost_item_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_lost_item_photos_item"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private LostItem lostItem;

    @Column(name = "request_id", nullable = false, length = 36, updatable = false)
    private String requestId;

    @Column(name = "image_hash", nullable = false, length = 64, updatable = false)
    private String imageHash;

    @Column(name = "byte_size", nullable = false, updatable = false)
    private long byteSize;

    @Column(nullable = false, updatable = false)
    private int width;

    @Column(nullable = false, updatable = false)
    private int height;

    @Lob
    @Column(name = "image_bytes", columnDefinition = "LONGBLOB")
    private byte[] imageBytes;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public LostItemPhoto(LostItem item, String requestId, String imageHash, byte[] bytes, int width, int height) {
        this.lostItem = item;
        this.requestId = requestId;
        this.imageHash = imageHash;
        this.byteSize = bytes.length;
        this.imageBytes = bytes;
        this.width = width;
        this.height = height;
        this.createdAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    public void remove() {
        if (deletedAt == null) {
            imageBytes = null;
            deletedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        }
    }
}
