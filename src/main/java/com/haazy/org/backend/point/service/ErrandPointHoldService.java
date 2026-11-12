package com.haazy.org.backend.point.service;

import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.entity.ErrandPointHold;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.sql.Connection;

/** Internal funding operations. Workflow callers must authorize selection, confirmation and cancellation. */
@Service
@RequiredArgsConstructor
public class ErrandPointHoldService {
    private final ErrandRepository errands;
    private final UserRepository users;
    private final BlockService blocks;
    private final ErrandPointHoldRepository holds;
    private final PointTransactionRepository transactions;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reserve(Long errandId) {
        Errand errand = lockedErrand(errandId);
        reserveOrAdjust(errand, errand.getPrice());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void adjust(Long errandId, long amount) {
        reserveOrAdjust(lockedErrand(errandId), amount);
    }

    private void reserveOrAdjust(Errand errand, long amount) {
        if (amount < 0 || amount > Integer.MAX_VALUE) throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        if (!"MATCHING".equals(errand.getStatus()) || errand.getPerformerId() != null) throw conflict();
        lockAccounts(errand.getRequesterId(), null);
        // READ_COMMITTED includes commits made while waiting for the account lock.
        ErrandPointHold hold = holds.findByErrandId(errand.getId()).orElse(null);
        if (hold != null && (!hold.getRequesterId().equals(errand.getRequesterId())
                || hold.getState() != PointHoldState.RESERVED || hold.getPerformerId() != null)) throw conflict();
        long previous = hold == null ? 0 : hold.getAmount();
        long available = transactions.balance(errand.getRequesterId())
                - holds.reservedByUser(errand.getRequesterId(), PointHoldState.RESERVED) + previous;
        if (amount > available) throw new BusinessException(ErrorCode.INSUFFICIENT_POINTS);
        if (hold == null) holds.save(new ErrandPointHold(errand.getId(), errand.getRequesterId(), amount));
        else hold.changeAmount(amount);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void assignPerformer(Long errandId, Long performerId) {
        Errand errand = lockedErrand(errandId);
        if (performerId == null || performerId < 1 || performerId.equals(errand.getRequesterId())) throw conflict();
        lockAccounts(errand.getRequesterId(), performerId);
        ErrandPointHold hold = requiredHold(errand);
        if (hold.getState() != PointHoldState.RESERVED) throw conflict();
        if (hold.getPerformerId() != null) {
            if (!hold.getPerformerId().equals(performerId) || !Objects.equals(errand.getPerformerId(), performerId)) throw conflict();
            return;
        }
        if (!"MATCHING".equals(errand.getStatus()) || errand.getPerformerId() != null) throw conflict();
        blocks.requireAllowed(errand.getRequesterId(), performerId);
        hold.assign(performerId);
        errand.assignFundedPerformer(performerId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void settle(Long errandId) {
        Errand errand = lockedErrand(errandId);
        Map<Long, User> accounts = lockAccounts(errand.getRequesterId(), errand.getPerformerId());
        ErrandPointHold hold = requiredHold(errand);
        if (hold.getState() == PointHoldState.SETTLED) return;
        if (hold.getState() != PointHoldState.RESERVED || hold.getPerformerId() == null
                || !Objects.equals(errand.getPerformerId(), hold.getPerformerId())
                || !"IN_PROGRESS".equals(errand.getStatus())) throw conflict();
        if (transactions.balance(errand.getRequesterId())
                < holds.reservedByUser(errand.getRequesterId(), PointHoldState.RESERVED)) throw conflict();
        if (hold.getAmount() > 0) {
            LocalDateTime now = LocalDateTime.now();
            transactions.save(new PointTransaction(accounts.get(hold.getRequesterId()), -hold.getAmount(),
                    "심부름 보상 지급 #" + errandId, now, "errand:" + errandId + ":debit"));
            transactions.save(new PointTransaction(accounts.get(hold.getPerformerId()), hold.getAmount(),
                    "심부름 수행 보상 #" + errandId, now, "errand:" + errandId + ":credit"));
        }
        hold.settle();
        errand.completeFundedErrand();
        transactions.flush();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void release(Long errandId) {
        Errand errand = lockedErrand(errandId);
        lockAccounts(errand.getRequesterId(), errand.getPerformerId());
        ErrandPointHold hold = holds.findByErrandId(errandId).orElse(null);
        if (hold == null) {
            errand.cancelFundedErrand(); // No ledger refund is invented for an unfunded legacy post.
            return;
        }
        if (!hold.getRequesterId().equals(errand.getRequesterId())) throw conflict();
        if (hold.getState() == PointHoldState.RELEASED) return;
        if (hold.getState() != PointHoldState.RESERVED) throw conflict();
        hold.release();
        errand.cancelFundedErrand();
    }

    private Errand lockedErrand(Long id) {
        if (!Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                Connection.TRANSACTION_READ_COMMITTED)) {
            throw new IllegalStateException("Funding must run in a READ_COMMITTED transaction");
        }
        return errands.findByIdForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.ERRAND_NOT_FOUND));
    }

    private ErrandPointHold requiredHold(Errand errand) {
        ErrandPointHold hold = holds.findByErrandId(errand.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.POINT_HOLD_NOT_FOUND));
        if (!hold.getRequesterId().equals(errand.getRequesterId())) throw conflict();
        return hold;
    }

    private Map<Long, User> lockAccounts(Long requesterId, Long performerId) {
        Map<Long, User> accounts = new HashMap<>();
        Stream.of(requesterId, performerId).filter(Objects::nonNull).distinct().sorted().forEach(id ->
                accounts.put(id, users.findByIdForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND))));
        return accounts;
    }

    private BusinessException conflict() { return new BusinessException(ErrorCode.POINT_HOLD_STATE_CONFLICT); }
}
