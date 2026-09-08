package com.haazy.org.backend.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.dto.UserDto.LoginRequest;
import com.haazy.org.backend.user.dto.UserDto.RegistrationStatusResponse;
import com.haazy.org.backend.user.dto.UserDto.SignupRequest;
import com.haazy.org.backend.user.dto.UserDto.SignupResponse;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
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
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private JwtProvider jwtProvider;

    private PasswordEncoder passwordEncoder;
    private UserService userService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        userService = new UserService(userRepository, passwordEncoder, jwtProvider);
    }

    @Test
    void signupEncryptsPasswordAndUsesDefaultGrade() {
        SignupRequest request = new SignupRequest(
                "haazy", "password123", "홍길동", "길동");
        when(userRepository.existsByUserId("haazy")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SignupResponse response = userService.signup(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        User savedUser = captor.getValue();
        assertThat(savedUser.getPassword()).isNotEqualTo("password123");
        assertThat(passwordEncoder.matches("password123", savedUser.getPassword())).isTrue();
        assertThat(response.grade()).isEqualTo("BRONZE");
    }

    @Test
    void signupRejectsDuplicateUserId() {
        SignupRequest request = new SignupRequest(
                "haazy", "password123", "홍길동", "길동");
        when(userRepository.existsByUserId("haazy")).thenReturn(true);

        assertThatThrownBy(() -> userService.signup(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.DUPLICATE_USER_ID));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void registrationStatusReturnsTrueForExistingUserId() {
        when(userRepository.existsByUserId("haazy")).thenReturn(true);

        RegistrationStatusResponse response = userService.getRegistrationStatus("haazy");

        assertThat(response.registered()).isTrue();
    }

    @Test
    void registrationStatusReturnsFalseForAvailableUserId() {
        when(userRepository.existsByUserId("new-user")).thenReturn(false);

        RegistrationStatusResponse response = userService.getRegistrationStatus("new-user");

        assertThat(response.registered()).isFalse();
    }

    @Test
    void loginReturnsAccessTokenWhenCredentialsMatch() {
        User user = User.builder()
                .id(1L)
                .userId("haazy")
                .password(passwordEncoder.encode("password123"))
                .name("홍길동")
                .nickname("길동")
                .grade("BRONZE")
                .build();
        when(userRepository.findByUserId("haazy")).thenReturn(Optional.of(user));
        when(jwtProvider.createAccessToken(user)).thenReturn("access-token");
        when(jwtProvider.getAccessTokenExpirationSeconds()).thenReturn(3600L);

        TokenResponse response = userService.login(new LoginRequest("haazy", "password123"));

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(3600L);
    }

    @Test
    void loginRejectsWrongPassword() {
        User user = User.builder()
                .userId("haazy")
                .password(passwordEncoder.encode("password123"))
                .grade("BRONZE")
                .build();
        when(userRepository.findByUserId("haazy")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.login(new LoginRequest("haazy", "wrong-password")))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.INVALID_CREDENTIALS));
        verify(jwtProvider, never()).createAccessToken(any());
    }
}
