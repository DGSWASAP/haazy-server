package com.haazy.org.backend.errand.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "errands", indexes = {
        @Index(name = "idx_errands_performer_status", columnList = "performer_id,status"),
        @Index(name = "idx_errands_requester_status_created", columnList = "requester_id,status,created_at,id")
})
@Getter
@NoArgsConstructor
public class Errand {

    /**
     * 기존 글의 기본 상태(status 컬럼) 값. 세부 진행 단계는 workflowStatus(enum)를 쓴다.
     * DB 값과 API 응답 형식을 바꾸지 않도록 컬럼은 문자열로 유지하고, 코드의 문자열 비교만 이 상수로 모은다.
     * JPQL 쿼리(ErrandRepository, ErrandActionRepository, ErrandApplicationRepository)도 같은 값을 쓴다.
     */
    public static final String STATUS_MATCHING = "MATCHING";
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "requester_id", nullable = false)
    private Long requesterId;

    @Column(name = "performer_id")
    private Long performerId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(nullable = false)
    private Integer price;

    @Column(nullable = false, length = 20)
    private String status;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.ColumnDefault("'MATCHING'")
    @Column(name = "workflow_status", nullable = false, length = 32)
    private ErrandWorkflowTypes.Stage workflowStatus = ErrandWorkflowTypes.Stage.MATCHING;

    @Column(name = "current_action_id")
    private Long currentActionId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Errand(
            Long requesterId,
            Long categoryId,
            String title,
            String content,
            Integer price
    ) {
        this.requesterId = requesterId;
        this.categoryId = categoryId;
        this.title = title;
        this.content = content;
        this.price = price;
        this.status = STATUS_MATCHING;
        this.createdAt = LocalDateTime.now();
    }

    public void update(Long categoryId, String title, String content, Integer price) {
        this.categoryId = categoryId;
        this.title = title;
        if (content != null) {
            this.content = content;
        }
        this.price = price;
    }

    public void assignFundedPerformer(Long performerId) {
        this.performerId = performerId;
        this.status = STATUS_IN_PROGRESS;
        this.workflowStatus = ErrandWorkflowTypes.Stage.IN_PROGRESS;
    }

    public void completeFundedErrand() {
        this.status = STATUS_COMPLETED;
        this.workflowStatus = ErrandWorkflowTypes.Stage.COMPLETED;
    }
    public void cancelFundedErrand() {
        this.status = STATUS_CANCELLED;
        this.workflowStatus = ErrandWorkflowTypes.Stage.CANCELLED;
    }
    /** 모집 중(수정·삭제·문의 가능) 상태인지 확인한다. */
    public boolean isMatching() {
        return STATUS_MATCHING.equals(status);
    }

    public boolean isInProgress() {
        return STATUS_IN_PROGRESS.equals(status);
    }

    public boolean isCompleted() {
        return STATUS_COMPLETED.equals(status);
    }

    public boolean isCancelled() {
        return STATUS_CANCELLED.equals(status);
    }

    public void setWorkflow(ErrandWorkflowTypes.Stage stage, Long actionId) {
        this.workflowStatus = stage;
        this.currentActionId = actionId;
    }
}
