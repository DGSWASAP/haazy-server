package com.haazy.org.backend.errand.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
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
@Table(name = "errand_photos", indexes =
        @Index(name = "idx_errand_photos_active", columnList = "errand_id,deleted_at,created_at,id"), uniqueConstraints =
        @UniqueConstraint(name = "uk_errand_photo_request", columnNames = {"errand_id", "request_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ErrandPhoto {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "errand_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_errand_photos_errand"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Errand errand;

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

    public ErrandPhoto(Errand errand, String requestId, String imageHash, byte[] bytes, int width, int height) {
        this.errand = errand;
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
