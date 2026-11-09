package com.haazy.org.backend.user.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmResponse;
import com.haazy.org.backend.user.entity.EmailVerification;
import com.haazy.org.backend.user.repository.EmailVerificationRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class EmailVerificationService {
    private static final int CODE_VALID_MINUTES = 1;
    private static final int TOKEN_VALID_MINUTES = 15;
    private static final int MAX_ATTEMPTS = 5;
    private static final int RESEND_SECONDS = 60;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailVerificationRepository repository;
    private final JavaMailSender mailSender;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;

    @Value("${spring.mail.properties.mail.smtp.auth:true}")
    private boolean smtpAuth = true;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${spring.mail.password:}")
    private String mailPassword;

    @Value("${app.mail.from:}")
    private String mailFrom;

    public void send(String rawEmail) {
        if (mailFrom.isBlank() || (smtpAuth && (mailUsername.isBlank() || mailPassword.isBlank()))) {
            throw new BusinessException(ErrorCode.EMAIL_AUTH_UNAVAILABLE);
        }
        String email = normalize(rawEmail);
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));

        // DB 트랜잭션: rate-limit 검사 및 인증 코드 저장 (트랜잭션 커밋 후 메일 발송)
        PreparedCode preparedCode = transactionTemplate.execute(status -> prepareCode(email, code));
        if (preparedCode == null) {
            throw new IllegalStateException("Email verification transaction returned no result");
        }

        // 트랜잭션 외부: 외부 SMTP 통신으로 DB 커넥션/락을 물고 있지 않음
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(email);
        message.setSubject("[Haazy] 이메일 인증번호");
        message.setText("Haazy 회원가입 인증번호는 " + code
                + " 입니다.\n\n1분 안에 입력해주세요. 본인이 요청하지 않았다면 이 메일을 무시해주세요.");
        try {
            mailSender.send(message);
        } catch (MailException exception) {
            transactionTemplate.executeWithoutResult(
                    status -> restorePreviousState(email, preparedCode));
            throw new BusinessException(ErrorCode.EMAIL_AUTH_UNAVAILABLE);
        }
    }

    private PreparedCode prepareCode(String email, String code) {
        LocalDateTime now = LocalDateTime.now();
        EmailVerification verification = repository.findByEmailForUpdate(email).orElse(null);
        if (verification != null && verification.getLastSentAt() != null
                && verification.getLastSentAt().plusSeconds(RESEND_SECONDS).isAfter(now)) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_RATE_LIMITED);
        }
        VerificationState previousState = verification == null
                ? null
                : VerificationState.from(verification);
        if (verification == null) {
            verification = new EmailVerification(email);
        }
        String codeHash = passwordEncoder.encode(code);
        verification.issueCode(codeHash, now, now.plusMinutes(CODE_VALID_MINUTES));
        repository.save(verification);
        return new PreparedCode(codeHash, previousState);
    }

    private void restorePreviousState(String email, PreparedCode preparedCode) {
        EmailVerification verification = repository.findByEmailForUpdate(email).orElse(null);
        if (verification == null || verification.getSignupTokenHash() != null
                || !verification.getCodeHash().equals(preparedCode.codeHash())) {
            return;
        }
        VerificationState previousState = preparedCode.previousState();
        if (previousState == null) {
            repository.delete(verification);
            return;
        }
        verification.restore(
                previousState.codeHash(),
                previousState.codeExpiresAt(),
                previousState.attempts(),
                previousState.lastSentAt(),
                previousState.signupTokenHash(),
                previousState.verifiedUntil());
    }

    public EmailVerificationConfirmResponse confirm(String rawEmail, String code) {
        String email = normalize(rawEmail);
        ConfirmResult result = transactionTemplate.execute(status -> confirmCode(email, code));
        if (result == null) {
            throw new IllegalStateException("Email verification transaction returned no result");
        }
        if (result.errorCode() != null) {
            throw new BusinessException(result.errorCode());
        }
        return result.response();
    }

    private ConfirmResult confirmCode(String email, String code) {
        EmailVerification verification = repository.findByEmailForUpdate(email)
                .orElse(null);
        if (verification == null) {
            return ConfirmResult.failure(ErrorCode.EMAIL_VERIFICATION_NOT_FOUND);
        }
        LocalDateTime now = LocalDateTime.now();
        if (verification.getSignupTokenHash() != null || !verification.getCodeExpiresAt().isAfter(now)) {
            return ConfirmResult.failure(ErrorCode.EMAIL_VERIFICATION_EXPIRED);
        }
        if (verification.getAttempts() >= MAX_ATTEMPTS) {
            return ConfirmResult.failure(ErrorCode.EMAIL_VERIFICATION_EXPIRED);
        }
        if (!passwordEncoder.matches(code, verification.getCodeHash())) {
            verification.recordFailedAttempt();
            return ConfirmResult.failure(ErrorCode.INVALID_EMAIL_VERIFICATION_CODE);
        }
        byte[] tokenBytes = new byte[32];
        RANDOM.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        verification.markVerified(hash(token), now.plusMinutes(TOKEN_VALID_MINUTES));
        return ConfirmResult.success(
                new EmailVerificationConfirmResponse(token, TOKEN_VALID_MINUTES * 60L));
    }

    @Transactional
    public void consume(String rawEmail, String token) {
        String email = normalize(rawEmail);
        EmailVerification verification = repository.findByEmailForUpdate(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.EMAIL_VERIFICATION_REQUIRED));
        if (token == null || verification.getSignupTokenHash() == null
                || verification.getVerifiedUntil() == null
                || !verification.getVerifiedUntil().isAfter(LocalDateTime.now())
                || !MessageDigest.isEqual(hash(token).getBytes(StandardCharsets.UTF_8),
                        verification.getSignupTokenHash().getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(ErrorCode.EMAIL_VERIFICATION_REQUIRED);
        }
        repository.delete(verification);
    }

    public String normalize(String email) {
        return EmailNormalizer.normalize(email);
    }

    private String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private record ConfirmResult(EmailVerificationConfirmResponse response, ErrorCode errorCode) {
        private static ConfirmResult success(EmailVerificationConfirmResponse response) {
            return new ConfirmResult(response, null);
        }

        private static ConfirmResult failure(ErrorCode errorCode) {
            return new ConfirmResult(null, errorCode);
        }
    }

    private record PreparedCode(String codeHash, VerificationState previousState) {
    }

    private record VerificationState(
            String codeHash,
            LocalDateTime codeExpiresAt,
            int attempts,
            LocalDateTime lastSentAt,
            String signupTokenHash,
            LocalDateTime verifiedUntil
    ) {
        private static VerificationState from(EmailVerification verification) {
            return new VerificationState(
                    verification.getCodeHash(),
                    verification.getCodeExpiresAt(),
                    verification.getAttempts(),
                    verification.getLastSentAt(),
                    verification.getSignupTokenHash(),
                    verification.getVerifiedUntil());
        }
    }
}
