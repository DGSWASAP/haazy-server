package com.haazy.org.backend.user.service;

import com.haazy.org.backend.security.GoogleEmailVerifier;
import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.dto.UserDto.LoginRequest;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmRequest;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmResponse;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationSendRequest;
import com.haazy.org.backend.user.dto.UserDto.GoogleLoginRequest;
import com.haazy.org.backend.user.dto.UserDto.SignupRequest;
import com.haazy.org.backend.user.dto.UserDto.SignupResponse;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {

    private static final UserGrade DEFAULT_GRADE = UserGrade.BRONZE;
    private static final String DUMMY_PASSWORD_HASH = new BCryptPasswordEncoder().encode("unused-login-password");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final GoogleEmailVerifier googleEmailVerifier;
    private final EmailVerificationService emailVerificationService;
    private final RefreshSessionService refreshSessionService;

    public void sendEmailVerification(EmailVerificationSendRequest request) {
        String email = emailVerificationService.normalize(request.email());
        emailVerificationService.send(email);
    }

    public EmailVerificationConfirmResponse confirmEmailVerification(
            EmailVerificationConfirmRequest request
    ) {
        return emailVerificationService.confirm(request.email(), request.code());
    }

    @Transactional
    public SignupResponse signup(SignupRequest request) {
        String email = emailVerificationService.normalize(request.email());
        emailVerificationService.consume(email, request.emailVerificationToken());
        if (userRepository.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }

        User user = User.builder()
                .email(email)
                .password(passwordEncoder.encode(request.password()))
                .name(request.name())
                .nickname(request.nickname())
                .grade(DEFAULT_GRADE)
                .build();

        try {
            return SignupResponse.from(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException exception) {
            // 동일 이메일 또는 구글 계정의 동시 가입은 DB unique 제약으로 차단한다.
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        if (request.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        User user = userRepository.findByEmail(normalizeEmail(request.email())).orElse(null);
        String hash = user == null ? DUMMY_PASSWORD_HASH : user.getPassword();
        if (!passwordEncoder.matches(request.password(), hash) || user == null) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }

        return tokenFor(user);
    }

    @Transactional
    public TokenResponse googleLogin(GoogleLoginRequest request) {
        var identity = googleEmailVerifier.verify(request.googleIdToken());
        return tokenFor(userRepository.findByGoogleSubject(identity.subject())
                .orElseThrow(() -> new BusinessException(ErrorCode.GOOGLE_ACCOUNT_NOT_REGISTERED)));
    }

    @Transactional
    public TokenResponse naverLogin(NaverOAuthClient.VerifiedIdentity identity) {
        return tokenFor(userRepository.findByNaverSubject(identity.subject())
                .orElseThrow(() -> new BusinessException(ErrorCode.NAVER_ACCOUNT_NOT_REGISTERED)));
    }

    @Transactional
    public void linkGoogle(Long userId, String currentPassword, String googleIdToken) {
        var identity = googleEmailVerifier.verify(googleIdToken);
        User user = verifyLinkOwner(userId, currentPassword, identity.email());
        if (user.getGoogleSubject() != null && !user.getGoogleSubject().equals(identity.subject())) {
            throw new BusinessException(ErrorCode.GOOGLE_ACCOUNT_CONFLICT);
        }
        user.linkGoogleAccount(identity.subject());
        saveSocialLink(user, ErrorCode.GOOGLE_ACCOUNT_CONFLICT);
    }

    @Transactional
    public void linkNaver(Long userId, String currentPassword, NaverOAuthClient.VerifiedIdentity identity) {
        User user = verifyLinkOwner(userId, currentPassword, identity.email());
        if (user.getNaverSubject() != null && !user.getNaverSubject().equals(identity.subject())) {
            throw new BusinessException(ErrorCode.NAVER_ACCOUNT_CONFLICT);
        }
        user.linkNaverAccount(identity.subject());
        saveSocialLink(user, ErrorCode.NAVER_ACCOUNT_CONFLICT);
    }

    private User verifyLinkOwner(Long userId, String currentPassword, String verifiedEmail) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (!user.getEmail().equals(normalizeEmail(verifiedEmail))
                || currentPassword.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
                || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        return user;
    }

    private void saveSocialLink(User user, ErrorCode conflict) {
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(conflict);
        }
    }

    private String normalizeEmail(String email) {
        return EmailNormalizer.normalize(email);
    }

    private TokenResponse tokenFor(User user) {
        return refreshSessionService.issue(user);
    }

}
