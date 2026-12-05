package com.haazy.org.backend.point.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminPointService {

    private final UserRepository users;
    private final PointTransactionRepository transactions;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void charge(long adminId, long userId, int amount, UUID requestId) {
        // Lock both accounts in the same order as errand settlement.
        User first = lockUser(Math.min(adminId, userId));
        User second = adminId == userId ? first : lockUser(Math.max(adminId, userId));
        User admin = adminId <= userId ? first : second;
        User recipient = userId <= adminId ? first : second;
        if (admin.getGrade() != UserGrade.ADMIN) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        String key = "admin-charge:" + adminId + ":" + requestId;
        var previous = transactions.findByReferenceKey(key);
        if (previous.isPresent()) {
            var transaction = previous.get();
            if (transaction.getUser().getId() != userId || transaction.getAmount() != amount) {
                throw new BusinessException(ErrorCode.POINT_CHARGE_REQUEST_CONFLICT);
            }
            return;
        }
        if (amount <= 0 || transactions.balance(userId) > Long.MAX_VALUE - amount) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        var now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        transactions.save(new PointTransaction(recipient, amount, "관리자 포인트 충전", now, key));
    }

    private User lockUser(long id) {
        return users.findByIdForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }
}
