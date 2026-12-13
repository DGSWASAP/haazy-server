package com.haazy.org.backend.user.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.entity.PasswordResetCode;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.PasswordResetCodeRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Slf4j
@RequiredArgsConstructor
public class PasswordResetService {
    private final UserRepository users;
    private final PasswordResetCodeRepository codes;
    private final UserProfileService profiles;
    private final TransactionTemplate transactions;
    private final JavaMailSender mail;
    private final SecureRandom random = new SecureRandom();
    private final ThreadPoolExecutor deliveries = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), Thread.ofPlatform().daemon().name("password-reset-", 0).factory());

    @Value("${app.mail.from:}")
    private String from;

    public void request(String email) {
        if (from.isBlank()) {
            throw new BusinessException(ErrorCode.EMAIL_AUTH_UNAVAILABLE);
        }
        Instant requestedAt = Instant.now();
        try {
            deliveries.execute(() -> deliver(email, requestedAt));
        } catch (RejectedExecutionException full) {
            throw new BusinessException(ErrorCode.EMAIL_AUTH_UNAVAILABLE);
        }
    }

    private void deliver(String email, Instant requestedAt) {
        // Do not issue stale queued requests after the resend window.
        if (!requestedAt.plusSeconds(60).isAfter(Instant.now())) return;
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String code = HexFormat.of().formatHex(bytes);
        try {
            Boolean issued = transactions.execute(status -> {
                User user = users.findByEmailForUpdate(email).orElse(null);
                if (user == null || !requestedAt.plusSeconds(60).isAfter(Instant.now())) return false;
                var challenge = codes.findForUpdate(user.getId()).orElseGet(() -> new PasswordResetCode(user));
                challenge.issue(digest(code), Instant.now().plusSeconds(600));
                codes.save(challenge);
                return true;
            });
            if (!Boolean.TRUE.equals(issued)) return;
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject("[Haazy] 비밀번호 재설정 코드");
            message.setText("비밀번호 재설정 코드: " + code + "\n10분 안에 입력하세요. 직접 요청하지 않았다면 무시하세요.");
            mail.send(message);
        } catch (RuntimeException unavailable) {
            // SMTP exception text may include the recipient or mail contents.
            log.warn("Password reset delivery failed ({})", unavailable.getClass().getSimpleName());
        }
    }

    public void reset(String email, String code, String password) {
        if (PasswordPolicy.exceedsBcryptLimit(password)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        Boolean changed = transactions.execute(status -> {
            // All issuers and consumers serialize on the same active account.
            User user = users.findByEmailForUpdate(email).orElse(null);
            if (user == null) return false;
            var challenge = codes.findForUpdate(user.getId()).orElse(null);
            if (challenge == null || !challenge.isUsable(Instant.now(), user.getSecurityVersion())) return false;
            if (!MessageDigest.isEqual(challenge.getCodeHash().getBytes(StandardCharsets.US_ASCII),
                    digest(code).getBytes(StandardCharsets.US_ASCII))) {
                challenge.recordFailure();
                return false;
            }
            profiles.replacePassword(user, password);
            codes.delete(challenge);
            return true;
        });
        // Throw after commit so an incorrect code consumes one attempt.
        if (!Boolean.TRUE.equals(changed)) throw new BusinessException(ErrorCode.INVALID_PASSWORD_RESET_CODE);
    }

    private static String digest(String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(code.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @PreDestroy
    void stop() {
        deliveries.shutdownNow();
    }
}
