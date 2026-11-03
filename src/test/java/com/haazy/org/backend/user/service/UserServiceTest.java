package com.haazy.org.backend.user.service;

import static org.mockito.Mockito.verifyNoInteractions;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.security.GoogleEmailVerifier;
import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.dto.UserDto.LoginRequest;
import com.haazy.org.backend.user.dto.UserDto.GoogleLoginRequest;
import com.haazy.org.backend.user.dto.UserDto.RegistrationStatusResponse;
import com.haazy.org.backend.user.dto.UserDto.SignupRequest;
import com.haazy.org.backend.user.dto.UserDto.SignupResponse;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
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

    @Mock
    private GoogleEmailVerifier googleEmailVerifier;

    @Mock
    private EmailVerificationService emailVerificationService;

    @Mock
    private RefreshSessionService refreshSessionService;

    private PasswordEncoder passwordEncoder;
    private UserService userService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        userService = new UserService(userRepository, passwordEncoder, jwtProvider,
                googleEmailVerifier, emailVerificationService, refreshSessionService);
    }

    @Test
    void signupEncryptsPasswordAndUsesDefaultGrade() {
        SignupRequest request = new SignupRequest(
                "haazy@gmail.com", "verification-token", "password123!", "홍길동", "길동");
        when(emailVerificationService.normalize("haazy@gmail.com")).thenReturn("haazy@gmail.com");
        when(userRepository.existsByEmail("haazy@gmail.com")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SignupResponse response = userService.signup(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        User savedUser = captor.getValue();
        assertThat(savedUser.getPassword()).isNotEqualTo("password123!");
        assertThat(passwordEncoder.matches("password123!", savedUser.getPassword())).isTrue();
        assertThat(savedUser.getEmail()).isEqualTo("haazy@gmail.com");
        assertThat(savedUser.getGoogleSubject()).isNull();
        assertThat(savedUser.getNaverSubject()).isNull();
        assertThat(response.email()).isEqualTo("haazy@gmail.com");
        assertThat(response.grade()).isEqualTo("BRONZE");
    }

    @Test
    void signupRejectsDuplicateEmail() {
        SignupRequest request = new SignupRequest(
                "haazy@gmail.com", "verification-token", "password123!", "홍길동", "길동");
        when(emailVerificationService.normalize("haazy@gmail.com")).thenReturn("haazy@gmail.com");
        when(userRepository.existsByEmail("haazy@gmail.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.signup(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.DUPLICATE_EMAIL));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void signupRejectsMissingEmailVerification() {
        when(emailVerificationService.normalize("haazy@gmail.com")).thenReturn("haazy@gmail.com");
        org.mockito.Mockito.doThrow(new BusinessException(ErrorCode.EMAIL_VERIFICATION_REQUIRED))
                .when(emailVerificationService).consume("haazy@gmail.com", "bad-token");
        assertThatThrownBy(() -> userService.signup(
                new SignupRequest("haazy@gmail.com", "bad-token", "Password1!", "이름", "별명")))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.EMAIL_VERIFICATION_REQUIRED));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void googleLoginRejectsUnregisteredEmail() {
        when(googleEmailVerifier.verify("token"))
                .thenReturn(new GoogleEmailVerifier.VerifiedEmail("new-sub", "new@gmail.com"));
        when(userRepository.findByGoogleSubject("new-sub")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("new@gmail.com")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> userService.googleLogin(new GoogleLoginRequest("token")))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.GOOGLE_ACCOUNT_NOT_REGISTERED));
    }

    @Test
    void concurrentSignupReturnsConflict() {
        when(emailVerificationService.normalize("new@gmail.com")).thenReturn("new@gmail.com");
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate"));
        assertThatThrownBy(() -> userService.signup(
                new SignupRequest("new@gmail.com", "token", "Password1!", "이름", "별명")))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.DUPLICATE_EMAIL));
    }

    @Test
    void googleLoginLinksMatchingVerifiedEmailAndReturnsToken() {
        User user = User.builder().id(1L).email("haazy@gmail.com")
                .password("encoded").grade(UserGrade.BRONZE).build();
        when(googleEmailVerifier.verify("token"))
                .thenReturn(new GoogleEmailVerifier.VerifiedEmail("google-sub", "haazy@gmail.com"));
        when(userRepository.findByGoogleSubject("google-sub")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("haazy@gmail.com")).thenReturn(Optional.of(user));
        when(jwtProvider.createAccessToken(user)).thenReturn("access-token");
        when(jwtProvider.getAccessTokenExpirationSeconds()).thenReturn(3600L);

        assertThat(userService.googleLogin(new GoogleLoginRequest("token")).accessToken())
                .isEqualTo("access-token");
        assertThat(user.getGoogleSubject()).isEqualTo("google-sub");
        verify(userRepository).saveAndFlush(user);
    }

    @Test
    void naverLoginLinksMatchingVerifiedEmailAndReturnsToken() {
        User user = User.builder().id(1L).email("haazy@naver.com")
                .password("encoded").grade(UserGrade.BRONZE).build();
        var identity = new NaverOAuthClient.VerifiedIdentity("naver-sub", "haazy@naver.com");
        when(userRepository.findByNaverSubject("naver-sub")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("haazy@naver.com")).thenReturn(Optional.of(user));
        when(jwtProvider.createAccessToken(user)).thenReturn("access-token");
        when(jwtProvider.getAccessTokenExpirationSeconds()).thenReturn(3600L);

        assertThat(userService.naverLogin(identity).accessToken()).isEqualTo("access-token");
        assertThat(user.getNaverSubject()).isEqualTo("naver-sub");
        verify(userRepository).saveAndFlush(user);
    }

    @Test
    void loginNormalizesEmail() {
        User user = User.builder().email("haazy@gmail.com")
                .password(passwordEncoder.encode("Password1!")).grade(UserGrade.BRONZE).build();
        when(userRepository.findByEmail("haazy@gmail.com")).thenReturn(Optional.of(user));
        when(jwtProvider.createAccessToken(user)).thenReturn("access-token");
        assertThat(userService.login(new LoginRequest("HAAZY@gmail.com", "Password1!")).accessToken())
                .isEqualTo("access-token");
    }

    @Test
    void registrationStatusReturnsTrueForExistingEmail() {
        when(userRepository.existsByEmail("haazy@example.com")).thenReturn(true);

        RegistrationStatusResponse response = userService.getRegistrationStatus("haazy@example.com");

        assertThat(response.registered()).isTrue();
    }

    @Test
    void registrationStatusReturnsFalseForAvailableEmail() {
        when(userRepository.existsByEmail("new@example.com")).thenReturn(false);

        RegistrationStatusResponse response = userService.getRegistrationStatus("new@example.com");

        assertThat(response.registered()).isFalse();
    }

    @Test
    void loginReturnsAccessTokenWhenCredentialsMatch() {
        User user = User.builder()
                .id(1L)
                .email("haazy@example.com")
                .password(passwordEncoder.encode("password123"))
                .name("홍길동")
                .nickname("길동")
                .grade(UserGrade.BRONZE)
                .build();
        when(userRepository.findByEmail("haazy@example.com")).thenReturn(Optional.of(user));
        when(jwtProvider.createAccessToken(user)).thenReturn("access-token");
        when(jwtProvider.getAccessTokenExpirationSeconds()).thenReturn(3600L);

        TokenResponse response = userService.login(new LoginRequest("haazy@example.com", "password123"));

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(3600L);
    }

    @Test
    void loginRejectsWrongPassword() {
        User user = User.builder()
                .email("haazy@example.com")
                .password(passwordEncoder.encode("password123"))
                .grade(UserGrade.BRONZE)
                .build();
        when(userRepository.findByEmail("haazy@example.com")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.login(new LoginRequest("haazy@example.com", "wrong-password")))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.INVALID_CREDENTIALS));
        verify(jwtProvider, never()).createAccessToken(any());
    }
}
