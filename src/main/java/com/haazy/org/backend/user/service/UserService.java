package com.haazy.org.backend.user.service;

import java.util.Locale;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.security.GoogleEmailVerifier;
import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.dto.UserDto.LoginRequest;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmRequest;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmResponse;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationSendRequest;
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
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {

    private static final UserGrade DEFAULT_GRADE = UserGrade.BRONZE;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final GoogleEmailVerifier googleEmailVerifier;
    private final EmailVerificationService emailVerificationService;

    @Transactional
    public void sendEmailVerification(EmailVerificationSendRequest request) {
        String email = emailVerificationService.normalize(request.email());
        if (userRepository.existsByUserId(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        emailVerificationService.send(email);
    }

    @Transactional
    public EmailVerificationConfirmResponse confirmEmailVerification(
            EmailVerificationConfirmRequest request
    ) {
        return emailVerificationService.confirm(request.email(), request.code());
    }

    @Transactional
    public SignupResponse signup(SignupRequest request) {
        String email = emailVerificationService.normalize(request.email());
        if (userRepository.existsByUserId(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        emailVerificationService.consume(email, request.emailVerificationToken());

        User user = User.builder()
                .userId(email)
                .password(passwordEncoder.encode(request.password()))
                .name(request.name())
                .nickname(request.nickname())
                .grade(DEFAULT_GRADE.name())
                .build();

        try {
            return SignupResponse.from(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException exception) {
            // 동일 이메일 또는 구글 계정의 동시 가입은 DB unique 제약으로 차단한다.
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
    }

    @Transactional(readOnly = true)
    public RegistrationStatusResponse getRegistrationStatus(String userId) {
        return new RegistrationStatusResponse(userRepository.existsByUserId(normalizeIdentifier(userId)));
    }

    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest request) {
        User user = userRepository.findByUserId(normalizeIdentifier(request.email()))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));

        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }

        return tokenFor(user);
    }

    @Transactional
    public TokenResponse googleLogin(GoogleLoginRequest request) {
        GoogleEmailVerifier.VerifiedEmail identity = googleEmailVerifier.verify(request.googleIdToken());
        User user = userRepository.findByGoogleSubject(identity.subject()).orElse(null);
        if (user == null) {
            user = userRepository.findByUserId(identity.email())
                    .orElseThrow(() -> new BusinessException(ErrorCode.GOOGLE_ACCOUNT_NOT_REGISTERED));
            if (user.getGoogleSubject() != null
                    && !user.getGoogleSubject().equals(identity.subject())) {
                throw new BusinessException(ErrorCode.GOOGLE_ACCOUNT_CONFLICT);
            }
            user.linkGoogleAccount(identity.subject());
            try {
                userRepository.saveAndFlush(user);
            } catch (DataIntegrityViolationException exception) {
                throw new BusinessException(ErrorCode.GOOGLE_ACCOUNT_CONFLICT);
            }
        }
        return tokenFor(user);
    }

    @Transactional
    public TokenResponse naverLogin(NaverOAuthClient.VerifiedIdentity identity) {
        User user = userRepository.findByNaverSubject(identity.subject()).orElse(null);
        if (user == null) {
            user = userRepository.findByUserId(identity.email())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NAVER_ACCOUNT_NOT_REGISTERED));
            if (user.getNaverSubject() != null
                    && !user.getNaverSubject().equals(identity.subject())) {
                throw new BusinessException(ErrorCode.NAVER_ACCOUNT_CONFLICT);
            }
            user.linkNaverAccount(identity.subject());
            try {
                userRepository.saveAndFlush(user);
            } catch (DataIntegrityViolationException exception) {
                throw new BusinessException(ErrorCode.NAVER_ACCOUNT_CONFLICT);
            }
        }
        return tokenFor(user);
    }

    private String normalizeIdentifier(String identifier) {
        // 기존 아이디의 대소문자는 보존하고 이메일만 정규화한다.
        return identifier.contains("@") ? identifier.trim().toLowerCase(Locale.ROOT) : identifier;
    }

    private TokenResponse tokenFor(User user) {
        String accessToken = jwtProvider.createAccessToken(user);
        return new TokenResponse(accessToken, "Bearer", jwtProvider.getAccessTokenExpirationSeconds());
    }

}
