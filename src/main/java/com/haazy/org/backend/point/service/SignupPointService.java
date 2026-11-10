package com.haazy.org.backend.point.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.dto.SignupPointResult;
import com.haazy.org.backend.point.dto.SignupPointResult.Status;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.entity.SignupPointGrant;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.point.repository.SignupPointGrantRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SignupPointService {
    public static final long SIGNUP_POINTS = 100;

    private final UserRepository users;
    private final PointTransactionRepository points;
    private final SignupPointGrantRepository grants;

    /** Only called after consuming the email verification token, in the signup transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public SignupPointResult awardForVerifiedSignup(Long userId) {
        var user = users.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (!user.getEmail().matches("[^@\\s]+@dgsw\\.hs\\.kr")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        String emailHash = SignupPointEmailKey.of(user.getEmail());
        var previous = grants.findForUpdate(emailHash);
        if (previous.isPresent()) {
            return new SignupPointResult(0, previous.get().getState() == SignupPointGrant.State.PAID
                    ? Status.ALREADY_PAID : Status.HISTORY_UNKNOWN);
        }

        var now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        var transaction = points.saveAndFlush(new PointTransaction(user, SIGNUP_POINTS,
                "학교 이메일 인증 가입 100P", now, "signup:" + emailHash));
        grants.saveAndFlush(SignupPointGrant.paid(emailHash, userId, transaction.getId(), now));
        return new SignupPointResult(SIGNUP_POINTS, Status.PAID);
    }
}
