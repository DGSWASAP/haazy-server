package com.haazy.org.backend.user.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.errand.service.ErrandPhotoViews;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.user.dto.UserProfileDto.PasswordChangeRequest;
import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

class UserProfileServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final PointTransactionRepository points = mock(PointTransactionRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final UserProfileService service = new UserProfileService(users, points, encoder,
            mock(ApplicationEventPublisher.class), mock(RefreshSessionRepository.class),
            mock(ErrandRepository.class), mock(CommunityPostRepository.class), mock(ErrandPhotoViews.class));

    @Test
    void unknownProfileReturnsUserNotFound() {
        when(users.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getProfile(99L))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND));
        verifyNoInteractions(points);
    }

    @Test
    void unknownUserCannotChangePassword() {
        when(users.findByIdForUpdate(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.changePassword(99L, new PasswordChangeRequest("Current1!", "NextPass2!")))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND));
        verifyNoInteractions(encoder);
    }
}
