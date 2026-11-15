package com.haazy.org.backend.errand.entity;

import static com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.*;
import jakarta.persistence.*;
import java.time.Duration;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name="errand_actions",indexes={
        @Index(name="idx_errand_action_due",columnList="status,deadline_at,id"),
        @Index(name="idx_errand_action_review",columnList="status,review_started_at,id")})
@Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class ErrandAction {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="errand_id",nullable=false,updatable=false)
    @OnDelete(action=OnDeleteAction.CASCADE) private Errand errand;
    @Column(name="request_key",nullable=false,length=36,updatable=false) private String requestKey;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16,updatable=false) private ActionKind kind;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private ActionStatus status;
    @Column(name="initiator_id",nullable=false,updatable=false) private Long initiatorId;
    @Column(nullable=false,length=1000,updatable=false) private String reason;
    @Column(name="requested_at",nullable=false,updatable=false) private Instant requestedAt;
    @Column(name="deadline_at",updatable=false) private Instant deadlineAt;
    @Column(name="responded_by") private Long respondedBy;
    @Enumerated(EnumType.STRING) @Column(name="response_decision",length=16) private ResponseDecision responseDecision;
    @Column(name="response_reason",length=1000) private String responseReason;
    @Column(name="responded_at") private Instant respondedAt;
    @Column(name="review_started_at") private Instant reviewStartedAt;
    @Enumerated(EnumType.STRING) @Column(name="review_cause",length=16) private ReviewCause reviewCause;
    @Column(name="review_requested_by") private Long reviewRequestedBy;
    @Column(name="review_reason",length=1000) private String reviewReason;
    @Enumerated(EnumType.STRING) @Column(length=16) private Resolution resolution;
    @Column(name="resolution_reason",length=2000) private String resolutionReason;
    @Column(name="resolved_by") private Long resolvedBy;
    @Column(name="resolved_at") private Instant resolvedAt;

    public ErrandAction(Errand errand,String key,ActionKind kind,Long actor,String reason,Instant now,boolean timed) {
        this.errand=errand; requestKey=key; this.kind=kind; initiatorId=actor; this.reason=reason;
        status=ActionStatus.PENDING; requestedAt=now; deadlineAt=timed?now.plus(Duration.ofHours(48)):null;
    }
    public void respond(Long actor,ResponseDecision decision,String reason,Instant now) {
        respondedBy=actor; responseDecision=decision; responseReason=reason; respondedAt=now;
        if(decision==ResponseDecision.AGREE) {
            status=ActionStatus.AGREED;
            resolution=kind==ActionKind.COMPLETION?Resolution.COMPLETE:Resolution.CANCEL;
            resolvedBy=actor; resolvedAt=now; resolutionReason=reason;
        }
    }
    public void escalate(ReviewCause cause,Long actor,String reason,Instant now) {
        status=ActionStatus.ESCALATED;
        if(reviewStartedAt==null) {
            reviewStartedAt=now; reviewCause=cause; reviewRequestedBy=actor; reviewReason=reason;
        }
    }
    public void resolve(Resolution decision,String reason,Long actor,Instant now) {
        status=ActionStatus.RESOLVED; resolution=decision; resolutionReason=reason; resolvedBy=actor; resolvedAt=now;
    }
}
