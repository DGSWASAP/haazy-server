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
import java.util.UUID;

import com.haazy.org.backend.errand.dto.ErrandWorkflowDto.ActionRequest;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.errand.service.ErrandWorkflowService;

@Service
@RequiredArgsConstructor
public class WithdrawalService {

    private final ErrandRepository errands;
    private final ErrandWorkflowService workflow;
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
                                user, principal.sessionId(), snapshot.pointBalance(), snapshot.cleanup().fingerprint())
                        : null;
        return new Preview(snapshot.pointBalance(), snapshot.cleanup().matching().size(),
                snapshot.cleanup().pending().size(), snapshot.blockers(), confirmation);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirm(JwtPrincipal principal, ConfirmRequest request) {
        if (!Boolean.TRUE.equals(request.consent())) {
            throw new BusinessException(ErrorCode.WITHDRAWAL_CONSENT_REQUIRED);
        }

        // Match selection and funding lock order. Never acquire a new errand lock after the account.
        var planned = previews.getPreview(principal.id()).cleanup();
        for (Long id : planned.errandIds()) {
            errands.findByIdForUpdate(id)
                    .orElseThrow(() -> new BusinessException(ErrorCode.WITHDRAWAL_CONFIRMATION_CHANGED));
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
        if (!planned.equals(snapshot.cleanup()) || !jwt.matchesWithdrawalConfirmation(
                request.confirmationToken(),
                user,
                principal.sessionId(),
                snapshot.pointBalance(), planned.fingerprint())) {
            throw new BusinessException(ErrorCode.WITHDRAWAL_CONFIRMATION_CHANGED);
        }

        for (var application : planned.pending()) {
            workflow.withdraw(application.errandId(), application.id(), userId);
        }
        for (Long id : planned.matching()) {
            workflow.requestCancellation(id, userId, new ActionRequest(UUID.randomUUID(), "회원 탈퇴"));
        }
        var remaining = previews.getPreview(userId);
        if (!remaining.blockers().isEmpty() || !remaining.cleanup().errandIds().isEmpty()) {
            throw new BusinessException(ErrorCode.WITHDRAWAL_BLOCKED);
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
