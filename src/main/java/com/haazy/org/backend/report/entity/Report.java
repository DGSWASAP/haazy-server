package com.haazy.org.backend.report.entity;

import jakarta.persistence.*;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(
        name = "user_reports",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_report_request",
                        columnNames = {"reporter_id", "request_id"}),
        indexes = {
            @Index(name = "idx_report_owner_created", columnList = "reporter_id,created_at,id"),
            @Index(name = "idx_report_status_created", columnList = "status,created_at,id"),
            @Index(name = "idx_report_created", columnList = "created_at,id")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Report {
    public enum TargetType {
        USER,
        COMMUNITY_POST,
        COMMUNITY_COMMENT,
        ERRAND,
        LOST_ITEM,
        CHAT_MESSAGE
    }

    public enum Status {
        PENDING,
        RESOLVED,
        DISMISSED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reporter_id", nullable = false, updatable = false)
    private Long reporterId;

    @Column(name = "request_id", nullable = false, updatable = false, length = 36)
    private String requestId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "target_type", nullable = false, updatable = false, length = 24)
    private TargetType targetType;

    @Column(name = "target_id", nullable = false, updatable = false)
    private Long targetId;

    @Column(name = "target_author_id", updatable = false)
    private Long targetAuthorId;

    @Column(name = "container_id", updatable = false)
    private Long containerId;

    @Column(nullable = false, updatable = false, length = 1000)
    private String reason;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status = Status.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "processed_by")
    private Long processedBy;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "resolution_note", length = 1000)
    private String resolutionNote;

    public Report(
            Long reporterId,
            String requestId,
            TargetType targetType,
            Long targetId,
            Long targetAuthorId,
            Long containerId,
            String reason,
            Instant createdAt) {
        this.reporterId = reporterId;
        this.requestId = requestId;
        this.targetType = targetType;
        this.targetId = targetId;
        this.targetAuthorId = targetAuthorId;
        this.containerId = containerId;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public void resolve(Status result, Long actor, String note, Instant now) {
        status = result;
        processedBy = actor;
        processedAt = now;
        resolutionNote = note;
    }
}
