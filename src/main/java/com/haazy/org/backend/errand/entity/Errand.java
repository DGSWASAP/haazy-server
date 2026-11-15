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
        this.status = "MATCHING";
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
        this.status = "IN_PROGRESS";
        this.workflowStatus = ErrandWorkflowTypes.Stage.IN_PROGRESS;
    }

    public void completeFundedErrand() {
        this.status = "COMPLETED";
        this.workflowStatus = ErrandWorkflowTypes.Stage.COMPLETED;
    }
    public void cancelFundedErrand() {
        this.status = "CANCELLED";
        this.workflowStatus = ErrandWorkflowTypes.Stage.CANCELLED;
    }
    public void setWorkflow(ErrandWorkflowTypes.Stage stage, Long actionId) {
        this.workflowStatus = stage;
        this.currentActionId = actionId;
    }
}
