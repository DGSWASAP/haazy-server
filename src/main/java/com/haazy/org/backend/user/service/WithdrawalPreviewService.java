package com.haazy.org.backend.user.service;

import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.ApplicationStatus;
import com.haazy.org.backend.errand.repository.ErrandApplicationRepository;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.Stage;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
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
        List<Long> matching = new ArrayList<>();
        for (var e : errands.findOpenForUser(userId)) {
            if (Errand.STATUS_MATCHING.equals(e.getStatus()) && userId.equals(e.getRequesterId())
                    && e.getPerformerId() == null && e.getStage() == Stage.MATCHING && e.getActionId() == null) {
                matching.add(e.getId());
            } else {
                blockers.add(Blocker.ERRAND_UNFINISHED);
            }
        }
        if (!holds.nonReleasable(userId, PointHoldState.RESERVED).isEmpty()) {
            blockers.add(Blocker.POINT_HOLD_OR_SETTLEMENT_PENDING);
        }
        var pending = applications.findPendingForMatchingErrand(userId, ApplicationStatus.APPLIED)
                .stream().map(a -> new Application(a.getErrandId(), a.getId())).toList();
        long balance = transactions.balance(userId);
        if (balance < 0) {
            blockers.add(Blocker.POINT_BALANCE_REVIEW_REQUIRED);
        }
        return new Preview(balance, List.copyOf(blockers), new Cleanup(List.copyOf(matching), pending));
    }

    public record Application(Long errandId, Long id) {}

    public record Cleanup(List<Long> matching, List<Application> pending) {
        List<Long> errandIds() {
            return Stream.concat(matching.stream(), pending.stream().map(Application::errandId))
                    .distinct().sorted().toList();
        }

        String fingerprint() {
            try {
                var digest = MessageDigest.getInstance("SHA-256");
                return HexFormat.of().formatHex(digest.digest(toString().getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    public record Preview(long pointBalance, List<Blocker> blockers, Cleanup cleanup) {}

    public enum Blocker {
        ERRAND_UNFINISHED,
        POINT_HOLD_OR_SETTLEMENT_PENDING,
        POINT_BALANCE_REVIEW_REQUIRED
    }
}
