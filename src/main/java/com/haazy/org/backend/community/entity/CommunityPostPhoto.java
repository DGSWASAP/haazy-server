package com.haazy.org.backend.community.entity;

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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "community_post_photos", uniqueConstraints = @UniqueConstraint(
        name = "uk_community_post_photo_order", columnNames = {"post_id", "sort_order"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CommunityPostPhoto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_community_post_photos_post"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private CommunityPost post;

    @Column(name = "sort_order", nullable = false, updatable = false)
    private int sortOrder;

    @Lob
    @Column(name = "image_bytes", nullable = false, updatable = false, columnDefinition = "LONGBLOB")
    private byte[] imageBytes;

    public CommunityPostPhoto(CommunityPost post, int sortOrder, byte[] imageBytes) {
        this.post = post;
        this.sortOrder = sortOrder;
        this.imageBytes = imageBytes;
    }
}
