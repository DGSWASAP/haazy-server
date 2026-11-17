package com.haazy.org.backend.user.service;

import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.ApplicationStatus;
import com.haazy.org.backend.errand.repository.ErrandApplicationRepository;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import java.util.EnumSet;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WithdrawalPreviewService {

    private final ErrandRepository errands;
    private final ErrandApplicationRepository applications;
    private final ErrandPointHoldRepository holds;
    private final PointTransactionRepository transactions;

    @Transactional(readOnly = true)
    public Preview getPreview(Long userId) {
        EnumSet<Blocker> blockers = EnumSet.noneOf(Blocker.class);
        for (String status : errands.findUnfinishedStatusesForUser(userId)) {
            blockers.add(Errand.STATUS_MATCHING.equals(status) ? Blocker.ERRAND_MATCHING : Blocker.ERRAND_UNFINISHED);
        }
        if (holds.activeForUser(userId, PointHoldState.RESERVED) > 0) {
            blockers.add(Blocker.POINT_HOLD_OR_SETTLEMENT_PENDING);
        }
        if (applications.existsPendingForMatchingErrand(userId, ApplicationStatus.APPLIED)) {
            blockers.add(Blocker.ERRAND_APPLICATION_PENDING);
        }
        long balance = transactions.balance(userId);
        if (balance < 0) {
            blockers.add(Blocker.POINT_BALANCE_REVIEW_REQUIRED);
        }
        return new Preview(balance, List.copyOf(blockers));
    }

    public record Preview(long pointBalance, List<Blocker> blockers) {}

    public enum Blocker {
        ERRAND_MATCHING,
        ERRAND_UNFINISHED,
        POINT_HOLD_OR_SETTLEMENT_PENDING,
        ERRAND_APPLICATION_PENDING,
        POINT_BALANCE_REVIEW_REQUIRED
    }
}
