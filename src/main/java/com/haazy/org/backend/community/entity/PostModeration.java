package com.haazy.org.backend.community.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "community_post_moderation", uniqueConstraints =
        @UniqueConstraint(name = "uk_post_moderation_request", columnNames = {"hidden_by", "request_id"}), indexes = {
        @Index(name = "idx_post_moderation_author", columnList = "author_id,created_at,id"),
        @Index(name = "idx_post_moderation_post", columnList = "post_id,created_at,id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PostModeration {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long postId;
    @Column(nullable = false)
    private Long authorId;
    @Column(nullable = false, length = 36)
    private String requestId;
    @Column(nullable = false, length = 100)
    private String rule;
    @Column(nullable = false, length = 1000)
    private String reason;
    @Column(nullable = false)
    private Long hiddenBy;
    @Column(nullable = false)
    private Instant createdAt;
    private Long restoredBy;
    private Instant restoredAt;
    @Column(length = 1000)
    private String restoreReason;

    public PostModeration(CommunityPost post, String requestId, String rule, String reason, Long actor, Instant now) {
        postId = post.getId();
        authorId = post.getAuthorId();
        this.requestId = requestId;
        this.rule = rule;
        this.reason = reason;
        hiddenBy = actor;
        createdAt = now;
    }

    public void restore(Long actor, String reason, Instant now) {
        restoredBy = actor;
        restoreReason = reason;
        restoredAt = now;
    }
}
