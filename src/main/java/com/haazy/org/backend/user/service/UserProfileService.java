package com.haazy.org.backend.user.service;

import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.errand.service.ErrandPhotoViews;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.UserSecurityChanged;
import com.haazy.org.backend.user.dto.UserProfileDto.PasswordChangeRequest;
import com.haazy.org.backend.user.dto.UserProfileDto.Response;
import com.haazy.org.backend.user.dto.UserProfileDto.UpdateRequest;
import com.haazy.org.backend.user.dto.UserProfileDto;
import com.haazy.org.backend.user.dto.PublicUserProfileDto;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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
    private final ErrandRepository errands;
    private final CommunityPostRepository communityPosts;
    private final ErrandPhotoViews photoViews;

    @Transactional(readOnly = true)
    public Response getProfile(Long userId) {
        User user = userRepository.findById(userId)
                .filter(userAccount -> !userAccount.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        return ownResponse(user);
    }

    @Transactional
    public Response updateProfile(Long userId, UpdateRequest request) {
        if ((request.name() == null && request.nickname() == null
                && request.avatarId() == null && request.introduction() == null)
                || (request.name() != null && request.name().isBlank())
                || (request.nickname() != null && request.nickname().isBlank())
                || (request.avatarId() != null && !request.avatarId().matches(UserProfileDto.AVATAR_IDS_PATTERN))
                || (request.introduction() != null && request.introduction().length() > 500)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        User user = findForUpdate(userId);
        user.updateProfile(request.name() == null ? null : request.name().strip(),
                request.nickname() == null ? null : request.nickname().strip(),
                request.avatarId(), request.introduction());
        return ownResponse(user);
    }

    @Transactional(readOnly = true)
    public PublicUserProfileDto.Response getPublicProfile(Long userId, int page, int size) {
        if (userId == null || userId < 1 || page < 0 || size < 1 || size > 100) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        User user = userRepository.findById(userId)
                .filter(userAccount -> !userAccount.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        Counts counts = counts(userId);
        var recruiting = errands.findByRequesterIdAndStatus(userId, Errand.STATUS_MATCHING, PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt", "id")));
        return new PublicUserProfileDto.Response(user.getId(), user.getNickname(), user.getGrade().name(),
                user.getAvatarId(), user.getIntroduction(), counts.pointBalance(), counts.completedErrands(),
                counts.communityPosts(), PublicUserProfileDto.RecruitingErrands.from(recruiting,
                        photoViews.forErrands(recruiting.getContent().stream().map(e -> e.getId()).toList())));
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
        replacePassword(user, request.newPassword());
    }

    // Caller holds the active account lock inside the password-change transaction.
    void replacePassword(User user, String newPassword) {
        user.changePassword(passwordEncoder.encode(newPassword));
        refreshSessions.deleteByUser_Id(user.getId());
        events.publishEvent(new UserSecurityChanged(user.getId(), user.getSecurityVersion()));
    }

    private User findForUpdate(Long userId) {
        return userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }

    private Response ownResponse(User user) {
        Counts counts = counts(user.getId());
        return Response.from(user, counts.pointBalance(), counts.completedErrands(), counts.communityPosts());
    }

    private Counts counts(Long userId) {
        return new Counts(pointTransactions.balance(userId),
                errands.countByPerformerIdAndStatus(userId, Errand.STATUS_COMPLETED), communityPosts.countByAuthorIdAndHiddenFalse(userId));
    }

    private record Counts(long pointBalance, long completedErrands, long communityPosts) {}
}
