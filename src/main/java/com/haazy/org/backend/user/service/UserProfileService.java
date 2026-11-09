package com.haazy.org.backend.user.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.UserSecurityChanged;
import com.haazy.org.backend.user.dto.UserProfileDto.PasswordChangeRequest;
import com.haazy.org.backend.user.dto.UserProfileDto.Response;
import com.haazy.org.backend.user.dto.UserProfileDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserProfileService {

    private final UserRepository userRepository;
    private final PointTransactionRepository pointTransactions;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;
    private final RefreshSessionRepository refreshSessions;

    @Transactional(readOnly = true)
    public Response getProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        return Response.from(user, pointTransactions.balance(userId));
    }

    @Transactional
    public Response updateProfile(Long userId, UpdateRequest request) {
        if ((request.name() == null && request.nickname() == null)
                || (request.name() != null && request.name().isBlank())
                || (request.nickname() != null && request.nickname().isBlank())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        User user = findForUpdate(userId);
        user.updateProfile(request.name() == null ? null : request.name().strip(),
                request.nickname() == null ? null : request.nickname().strip());
        return Response.from(user, pointTransactions.balance(userId));
    }

    @Transactional
    public void changePassword(Long userId, PasswordChangeRequest request) {
        // BCrypt accepts at most 72 UTF-8 bytes; character validation alone is insufficient.
        if (PasswordPolicy.exceedsBcryptLimit(request.currentPassword())
                || PasswordPolicy.exceedsBcryptLimit(request.newPassword())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        User user = findForUpdate(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new BusinessException(ErrorCode.INVALID_CURRENT_PASSWORD);
        }
        user.changePassword(passwordEncoder.encode(request.newPassword()));
        refreshSessions.deleteByUser_Id(userId);
        events.publishEvent(new UserSecurityChanged(userId, user.getSecurityVersion()));
    }

    private User findForUpdate(Long userId) {
        return userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }
}
