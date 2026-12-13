package com.haazy.org.backend.point.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.entity.WithdrawalPointReceipt;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.point.repository.WithdrawalPointReceiptRepository;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import java.sql.Connection;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
public class WithdrawalPointService {

    private final UserRepository users;
    private final ErrandPointHoldRepository holds;
    private final PointTransactionRepository transactions;
    private final WithdrawalPointReceiptRepository receipts;
    private final PointLedgerClock ledgerClock;

    /**
     * Joins the final withdrawal transaction after consent and workflow checks.
     * Callers that lock errands must acquire those locks before the account lock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordForfeiture(Long userId, long confirmedBalance) {
        if (!Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                Connection.TRANSACTION_READ_COMMITTED)) {
            throw new IllegalStateException("Withdrawal must run in a READ_COMMITTED transaction");
        }

        User user = users.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        var receipt = receipts.findById(userId);
        if (receipt.isPresent()) {
            if (receipt.get().getAmount() != confirmedBalance) throw confirmationChanged();
            return;
        }

        if (holds.activeForUser(userId, PointHoldState.RESERVED) > 0) {
            throw new BusinessException(ErrorCode.USER_HAS_RESERVED_POINTS);
        }
        long balance = transactions.balance(userId);
        if (balance < 0 || balance != confirmedBalance) throw confirmationChanged();

        var now = ledgerClock.now();
        receipts.saveAndFlush(new WithdrawalPointReceipt(userId, balance, now));
        if (balance > 0) {
            transactions.saveAndFlush(new PointTransaction(
                    user, -balance, "회원 탈퇴로 인한 포인트 소멸", now, "withdrawal:" + userId));
        }
    }

    private BusinessException confirmationChanged() {
        return new BusinessException(ErrorCode.WITHDRAWAL_CONFIRMATION_CHANGED);
    }
}
