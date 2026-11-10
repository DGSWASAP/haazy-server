package com.haazy.org.backend.point.dto;

import com.haazy.org.backend.point.repository.PointSummaryRepository.Snapshot;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "PointSummaryResponse", description = "본인의 전체 원장·보관 기록과 활동 집계. 모든 금액의 단위는 P")
public record PointSummaryDto(
        @Schema(description = "전체 포인트 거래의 합계. 내역이 없으면 0") long confirmedBalance,
        @Schema(description = "본인이 요청한 심부름에 현재 보관 중인 금액") long reservedPoints,
        @Schema(description = "확정 잔액에서 보관액을 뺀 금액. 원장·보관액이 불일치하면 null", types = {"integer", "null"}, format = "int64") Long availableBalance,
        @Schema(description = "본인이 수행자로 선정된 보관금 합계. 보관 기록 없는 유료 수행 건이 있으면 null", types = {"integer", "null"}, format = "int64") Long pendingRewardPoints,
        boolean balanceConsistent,
        boolean pendingRewardPointsKnown,
        @Schema(description = "본인이 수행자인 COMPLETED 심부름 수") long completedErrandCount,
        @Schema(description = "현재 존재하는 본인 커뮤니티 글 수. 댓글·심부름·분실물 제외") long communityPostCount,
        @Schema(description = "보관 기록 없이 남아 있는 본인의 유료 요청 수. 자동으로 보관액을 만들지 않음") long unfundedRequestedErrandCount,
        @Schema(description = "보관 기록 없는 유료 수행 건 수. 1 이상이면 지급 대기액 미확인") long unfundedAssignedErrandCount) {

    public static PointSummaryDto from(Snapshot row) {
        Long available = null;
        try {
            long candidate = Math.subtractExact(row.getConfirmedBalance(), row.getReservedPoints());
            if (candidate >= 0) available = candidate;
        } catch (ArithmeticException overflow) {
            // Invalid legacy data is not represented as spendable points.
        }
        boolean consistent = available != null;
        boolean pendingKnown = row.getUnfundedAssignedErrandCount() == 0;
        return new PointSummaryDto(row.getConfirmedBalance(), row.getReservedPoints(),
                available, pendingKnown ? row.getPendingRewardPoints() : null,
                consistent, pendingKnown, row.getCompletedErrandCount(), row.getCommunityPostCount(),
                row.getUnfundedRequestedErrandCount(), row.getUnfundedAssignedErrandCount());
    }
}
