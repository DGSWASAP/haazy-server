package com.haazy.org.backend.user.service;

import com.haazy.org.backend.chat.service.ChatAccountAnonymizer;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.service.WithdrawalPointService;
import com.haazy.org.backend.security.AccessSessionValidator;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.security.UserSecurityChanged;
import com.haazy.org.backend.settings.repository.NotificationPreferenceRepository;
import com.haazy.org.backend.user.dto.WithdrawalDto.ConfirmRequest;
import com.haazy.org.backend.user.dto.WithdrawalDto.Preview;
import com.haazy.org.backend.user.repository.EmailVerificationRepository;
import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import com.haazy.org.backend.user.repository.UserRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Service
@RequiredArgsConstructor
public class WithdrawalService {

    private final UserRepository users;
    private final WithdrawalPreviewService previews;
    private final WithdrawalPointService points;
    private final ChatAccountAnonymizer chat;
    private final RefreshSessionRepository refreshSessions;
    private final EmailVerificationRepository emailVerifications;
    private final NotificationPreferenceRepository notificationPreferences;
    private final AccessSessionValidator accessSessions;
    private final JwtProvider jwt;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Preview preview(JwtPrincipal principal) {
        var user =
                users.findById(principal.id())
                        .filter(account -> !account.isWithdrawn())
                        .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        var snapshot = previews.getPreview(user.getId());
        String confirmation =
                snapshot.blockers().isEmpty()
                        ? jwt.createWithdrawalConfirmation(
                                user, principal.sessionId(), snapshot.pointBalance())
                        : null;
        return new Preview(snapshot.pointBalance(), snapshot.blockers(), confirmation);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirm(JwtPrincipal principal, ConfirmRequest request) {
        if (!Boolean.TRUE.equals(request.consent())) {
            throw new BusinessException(ErrorCode.WITHDRAWAL_CONSENT_REQUIRED);
        }

        var user =
                users.findByIdForUpdate(principal.id())
                        .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!accessSessions.isActive(principal)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }

        Long userId = user.getId();
        var snapshot = previews.getPreview(userId);
        if (!snapshot.blockers().isEmpty()) {
            throw new BusinessException(ErrorCode.WITHDRAWAL_BLOCKED);
        }
        if (!jwt.matchesWithdrawalConfirmation(
                request.confirmationToken(),
                user,
                principal.sessionId(),
                snapshot.pointBalance())) {
            throw new BusinessException(ErrorCode.WITHDRAWAL_CONFIRMATION_CHANGED);
        }

        points.recordForfeiture(userId, snapshot.pointBalance());
        String previousEmail = EmailNormalizer.normalize(user.getEmail());
        user.withdraw(clock.instant());
        chat.anonymize(userId, previousEmail, user.getEmail());
        refreshSessions.deleteByUser_Id(userId);
        emailVerifications.deleteForEmail(previousEmail);
        notificationPreferences.deleteById(userId);
        events.publishEvent(new UserSecurityChanged(userId, user.getSecurityVersion()));
    }
}
