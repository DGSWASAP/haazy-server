package com.haazy.org.backend.user.service;

import static org.mockito.Mockito.verifyNoInteractions;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.security.GoogleEmailVerifier;
import com.haazy.org.backend.user.dto.UserDto.LoginRequest;
import com.haazy.org.backend.user.dto.UserDto.GoogleLoginRequest;
import com.haazy.org.backend.user.dto.UserDto.SignupRequest;
import com.haazy.org.backend.user.dto.UserDto.SignupResponse;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.point.dto.SignupPointResult;
import com.haazy.org.backend.point.service.SignupPointService;
import java.util.List;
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
    private GoogleEmailVerifier googleEmailVerifier;

    @Mock
    private EmailVerificationService emailVerificationService;

    @Mock
    private RefreshSessionService refreshSessionService;

    @Mock
    private SignupPointService signupPoints;

    private PasswordEncoder passwordEncoder;
    private UserService userService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        userService = new UserService(userRepository, passwordEncoder,
                googleEmailVerifier, emailVerificationService, refreshSessionService, signupPoints);
        var guides = new com.haazy.org.backend.settings.service.GuideService(
                "https://example.invalid/terms#child-safety", "", "");
        org.springframework.test.util.ReflectionTestUtils.setField(guides, "termsVersion", "test-v2");
        org.springframework.test.util.ReflectionTestUtils.setField(userService, "guideService", guides);
    }

    @Test
    void legacySignupWithCompatibilityEnabledStoresNoAgreement() {
        org.springframework.test.util.ReflectionTestUtils.setField(userService, "allowLegacyWithoutTerms", true);
        String email = "legacy@dgsw.hs.kr";
        when(emailVerificationService.normalize(email)).thenReturn(email);
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(user, "id", 9L);
            return user;
        });
        when(signupPoints.awardForVerifiedSignup(9L))
                .thenReturn(new SignupPointResult(100, SignupPointResult.Status.PAID));

        userService.signup(new SignupRequest(email, "token", "Password1!", "이름", "별명"));

        var captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getAcceptedTermsVersion()).isNull();
        assertThat(captor.getValue().getTermsAcceptedAt()).isNull();
    }

    @Test
    void signupEncryptsPasswordAndUsesDefaultGrade() {
        String password = "Pass1!" + "한".repeat(22);
        SignupRequest request = new SignupRequest(
                "haazy@dgsw.hs.kr", "verification-token", password, "\u2003홍길동 ", " 길동\u2003", "test-v2");
        when(emailVerificationService.normalize("haazy@dgsw.hs.kr")).thenReturn("haazy@dgsw.hs.kr");
        when(userRepository.existsByEmail("haazy@dgsw.hs.kr")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> {
                    User user = invocation.getArgument(0);
                    org.springframework.test.util.ReflectionTestUtils.setField(user, "id", 7L);
                    return user;
                });
        when(signupPoints.awardForVerifiedSignup(7L))
                .thenReturn(new SignupPointResult(100, SignupPointResult.Status.PAID));

        SignupResponse response = userService.signup(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        User savedUser = captor.getValue();
        assertThat(savedUser.getPassword()).isNotEqualTo(password);
        assertThat(passwordEncoder.matches(password, savedUser.getPassword())).isTrue();
        assertThat(savedUser.getName()).isEqualTo("홍길동");
        assertThat(savedUser.getNickname()).isEqualTo("길동");
        assertThat(savedUser.getEmail()).isEqualTo("haazy@dgsw.hs.kr");
        assertThat(savedUser.getGoogleSubject()).isNull();
        assertThat(response.email()).isEqualTo("haazy@dgsw.hs.kr");
        assertThat(response.grade()).isEqualTo("BRONZE");
        assertThat(response.signupBonusPoints()).isEqualTo(100);
        assertThat(response.signupBonusStatus()).isEqualTo(SignupPointResult.Status.PAID);
        verify(signupPoints).awardForVerifiedSignup(7L);
    }

    @Test
    void pointPersistenceFailureIsNotMisreportedAsDuplicateEmail() {
        when(emailVerificationService.normalize("new@dgsw.hs.kr")).thenReturn("new@dgsw.hs.kr");
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(user, "id", 8L);
            return user;
        });
        var failure = new DataIntegrityViolationException("point persistence failure");
        org.mockito.Mockito.doThrow(failure).when(signupPoints).awardForVerifiedSignup(8L);

        assertThatThrownBy(() -> userService.signup(new SignupRequest(
                "new@dgsw.hs.kr", "token", "Password1!", "이름", "별명", "test-v2"))).isSameAs(failure);
    }

    @Test
    void signupRejectsPasswordLongerThan72Utf8Bytes() {
        for (String password : List.of("Password1!" + "한".repeat(21), "Password1!" + "😀".repeat(16))) {
            var request = new SignupRequest("haazy@dgsw.hs.kr", "verification-token", password, "이름", "별명", "test-v2");

            assertThatThrownBy(() -> userService.signup(request))
                    .isInstanceOfSatisfying(BusinessException.class,
                            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        }
        verifyNoInteractions(emailVerificationService, userRepository);
    }

    @Test
    void signupRejectsDuplicateEmail() {
        String password = "Pass1!" + "한".repeat(22);
        SignupRequest request = new SignupRequest(
                "haazy@gmail.com", "verification-token", password, " 홍길동 ", " 길동 ", "test-v2");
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
                new SignupRequest("haazy@gmail.com", "bad-token", "Password1!", "이름", "별명", "test-v2")))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.EMAIL_VERIFICATION_REQUIRED));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void googleLoginRejectsUnregisteredEmail() {
        when(googleEmailVerifier.verify("token"))
                .thenReturn(new GoogleEmailVerifier.VerifiedEmail("new-sub", "new@gmail.com"));
        when(userRepository.findByGoogleSubject("new-sub")).thenReturn(Optional.empty());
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
                new SignupRequest("new@gmail.com", "token", "Password1!", "이름", "별명", "test-v2")))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.DUPLICATE_EMAIL));
    }

    @Test
    void googleLoginDoesNotLookUpExistingAccountsByEmail() {
        when(googleEmailVerifier.verify("token"))
                .thenReturn(new GoogleEmailVerifier.VerifiedEmail("google-sub", "haazy@gmail.com"));

        assertThatThrownBy(() -> userService.googleLogin(new GoogleLoginRequest("token")))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.GOOGLE_ACCOUNT_NOT_REGISTERED));
        verify(userRepository, never()).findByEmail(any());
    }

    @Test
    void googleLinkRequiresMatchingEmailAndCurrentPassword() {
        User user = User.builder().id(1L).email("haazy@gmail.com")
                .password(passwordEncoder.encode("Password1!")).grade(UserGrade.BRONZE).build();
        when(googleEmailVerifier.verify("token"))
                .thenReturn(new GoogleEmailVerifier.VerifiedEmail("google-sub", "haazy@gmail.com"));
        when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.linkGoogle(1L, "WrongPassword", "token"))
                .isInstanceOf(BusinessException.class);
        assertThat(user.getGoogleSubject()).isNull();
        userService.linkGoogle(1L, "Password1!", "token");
        assertThat(user.getGoogleSubject()).isEqualTo("google-sub");
        verify(userRepository).saveAndFlush(user);
    }

    @Test
    void loginNormalizesEmail() {
        User user = User.builder().email("haazy@gmail.com")
                .password(passwordEncoder.encode("Password1!")).grade(UserGrade.BRONZE).build();
        when(userRepository.findByEmail("haazy@gmail.com")).thenReturn(Optional.of(user));
        when(refreshSessionService.issue(user)).thenReturn(new TokenResponse("access-token", "Bearer", 3600, "refresh"));
        assertThat(userService.login(new LoginRequest("HAAZY@gmail.com", "Password1!")).accessToken())
                .isEqualTo("access-token");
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
        when(refreshSessionService.issue(user)).thenReturn(new TokenResponse("access-token", "Bearer", 3600, "refresh"));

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
        verify(refreshSessionService, never()).issue(any());
    }
}
