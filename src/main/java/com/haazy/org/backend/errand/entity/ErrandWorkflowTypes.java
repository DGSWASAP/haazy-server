package com.haazy.org.backend.errand.entity;

public final class ErrandWorkflowTypes {
    private ErrandWorkflowTypes() {}
    public enum Stage { MATCHING, IN_PROGRESS, COMPLETION_PENDING, CANCELLATION_PENDING, UNDER_REVIEW, COMPLETED, CANCELLED }
    public enum ApplicationStatus { APPLIED, WITHDRAWN, SELECTED, REJECTED }
    public enum ActionKind { COMPLETION, CANCELLATION }
    public enum ActionStatus { PENDING, AGREED, ESCALATED, RESOLVED }
    public enum ResponseDecision { AGREE, DISAGREE }
    public enum Resolution { COMPLETE, CANCEL }
    public enum ReviewCause { TIMEOUT, DISAGREEMENT }
    public enum Operation { APPLY, COMPLETION, CANCELLATION }
}
