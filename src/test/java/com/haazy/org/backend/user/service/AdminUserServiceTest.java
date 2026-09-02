package com.haazy.org.backend.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.user.dto.AdminUserDto.CreateRequest;
import com.haazy.org.backend.user.dto.AdminUserDto.Response;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.exception.BusinessException;
import com.haazy.org.backend.user.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

    @Mock
    private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private AdminUserService adminUserService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        adminUserService = new AdminUserService(userRepository, passwordEncoder);
    }

    @Test
    void createEncryptsPasswordAndSavesRequestedGrade() {
        CreateRequest request = new CreateRequest(
                "managed-user", "Password1!", "홍길동", "길동", UserGrade.SILVER);
        when(userRepository.existsByUserId("managed-user")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Response response = adminUserService.create(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        User savedUser = captor.getValue();
        assertThat(passwordEncoder.matches("Password1!", savedUser.getPassword())).isTrue();
        assertThat(response.grade()).isEqualTo("SILVER");
    }

    @Test
    void createRejectsDuplicateUserId() {
        CreateRequest request = new CreateRequest(
                "managed-user", "Password1!", "홍길동", "길동", UserGrade.BRONZE);
        when(userRepository.existsByUserId("managed-user")).thenReturn(true);

        assertThatThrownBy(() -> adminUserService.create(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.DUPLICATE_USER_ID));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void getByUserIdReturnsExistingUser() {
        User user = user(2L, "managed-user", UserGrade.SILVER);
        when(userRepository.findByUserId("managed-user")).thenReturn(Optional.of(user));

        Response response = adminUserService.getByUserId("managed-user");

        assertThat(response.id()).isEqualTo(2L);
        assertThat(response.userId()).isEqualTo("managed-user");
        assertThat(response.grade()).isEqualTo("SILVER");
    }

    @Test
    void getByUserIdRejectsUnknownUser() {
        when(userRepository.findByUserId("unknown-user")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adminUserService.getByUserId("unknown-user"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.USER_NOT_FOUND));
    }

    @Test
    void updateChangesOnlyEditableFields() {
        User user = user(2L, "managed-user", UserGrade.BRONZE);
        when(userRepository.findByUserId("managed-user")).thenReturn(Optional.of(user));

        Response response = adminUserService.update(
                "managed-user", new UpdateRequest("김관리", "관리됨", UserGrade.GOLD));

        assertThat(response.userId()).isEqualTo("managed-user");
        assertThat(response.name()).isEqualTo("김관리");
        assertThat(response.nickname()).isEqualTo("관리됨");
        assertThat(response.grade()).isEqualTo("GOLD");
    }

    @Test
    void updateChangesOnlyProvidedFieldAndKeepsExistingValues() {
        User user = user(2L, "managed-user", UserGrade.SILVER);
        when(userRepository.findByUserId("managed-user")).thenReturn(Optional.of(user));

        Response response = adminUserService.update(
                "managed-user", new UpdateRequest(null, "새 닉네임", null));

        assertThat(response.name()).isEqualTo("홍길동");
        assertThat(response.nickname()).isEqualTo("새 닉네임");
        assertThat(response.grade()).isEqualTo("SILVER");
    }

    @Test
    void updateKeepsExistingValuesForBlankFields() {
        User user = user(2L, "managed-user", UserGrade.GOLD);
        when(userRepository.findByUserId("managed-user")).thenReturn(Optional.of(user));

        Response response = adminUserService.update(
                "managed-user", new UpdateRequest("", "   ", null));

        assertThat(response.name()).isEqualTo("홍길동");
        assertThat(response.nickname()).isEqualTo("길동");
        assertThat(response.grade()).isEqualTo("GOLD");
    }

    @Test
    void updateRejectsUnknownUser() {
        when(userRepository.findByUserId("unknown-user")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adminUserService.update(
                "unknown-user", new UpdateRequest("김관리", "관리됨", UserGrade.GOLD)))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.USER_NOT_FOUND));
    }

    @Test
    void deleteRemovesExistingUser() {
        User user = user(2L, "managed-user", UserGrade.BRONZE);
        when(userRepository.findByUserId("managed-user")).thenReturn(Optional.of(user));

        adminUserService.delete("managed-user", "admin");

        verify(userRepository).delete(user);
    }

    @Test
    void deleteRejectsAdminOwnAccount() {
        User admin = user(1L, "admin", UserGrade.ADMIN);
        when(userRepository.findByUserId("admin")).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> adminUserService.delete("admin", "admin"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.SELF_DELETION_NOT_ALLOWED));
        verify(userRepository, never()).delete(any());
    }

    @Test
    void deleteRejectsUnknownUserId() {
        when(userRepository.findByUserId("unknown-user")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adminUserService.delete("unknown-user", "admin"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.USER_NOT_FOUND));
    }

    private User user(Long id, String userId, UserGrade grade) {
        return User.builder()
                .id(id)
                .userId(userId)
                .password("encoded-password")
                .name("홍길동")
                .nickname("길동")
                .grade(grade.name())
                .build();
    }
}
