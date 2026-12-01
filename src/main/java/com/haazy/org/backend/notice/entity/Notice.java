package com.haazy.org.backend.notice.entity;

import jakarta.persistence.*;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 관리자가 작성하고 로그인한 회원이 앱 안에서 보는 공지. (docs/sql/notices.sql) */
@Entity
@Table(name = "notices", indexes = @Index(name = "idx_notice_created", columnList = "created_at,id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notice {
    public static final int TITLE_MAX = 100;
    public static final int CONTENT_MAX = 5000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "author_id", nullable = false, updatable = false)
    private Long authorId;

    @Column(nullable = false, length = TITLE_MAX)
    private String title;

    @Column(nullable = false, length = CONTENT_MAX)
    private String content;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Notice(Long authorId, String title, String content, Instant now) {
        this.authorId = authorId;
        this.title = title;
        this.content = content;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String title, String content, Instant now) {
        this.title = title;
        this.content = content;
        this.updatedAt = now;
    }
}
