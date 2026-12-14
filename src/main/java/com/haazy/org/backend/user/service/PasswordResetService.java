package com.haazy.org.backend.user.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.entity.PasswordResetCode;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.PasswordResetCodeRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.PasswordResetSecrets.Stage;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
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
    public static final int TOKEN_SECONDS = 300;

    private final UserRepository users;
    private final PasswordResetCodeRepository codes;
    private final UserProfileService profiles;
    private final TransactionTemplate transactions;
    private final JavaMailSender mail;
    private final PasswordResetSecrets secrets;
    private final ThreadPoolExecutor deliveries = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), Thread.ofPlatform().daemon().name("password-reset-", 0).factory());

    @Value("${app.mail.from:}")
    private String from;

    public void request(String email) {
        request(email, Stage.LEGACY);
    }

    public void requestOtp(String email) {
        request(email, Stage.PIN);
    }

    private void request(String email, Stage stage) {
        if (from.isBlank()) {
            throw new BusinessException(ErrorCode.EMAIL_AUTH_UNAVAILABLE);
        }
        Instant requestedAt = Instant.now();
        try {
            deliveries.execute(() -> deliver(email, requestedAt, stage));
        } catch (RejectedExecutionException full) {
            throw new BusinessException(ErrorCode.EMAIL_AUTH_UNAVAILABLE);
        }
    }

    private void deliver(String email, Instant requestedAt, Stage stage) {
        // Do not issue stale queued requests after the resend window.
        if (!requestedAt.plusSeconds(60).isAfter(Instant.now())) return;
        try {
            String code = transactions.execute(status -> {
                User user = users.findByEmailForUpdate(email).orElse(null);
                if (user == null || !requestedAt.plusSeconds(60).isAfter(Instant.now())) return null;
                var challenge = codes.findForUpdate(user.getId()).orElseGet(() -> new PasswordResetCode(user));
                String value, hash;
                do {
                    value = secrets.generate(stage);
                    hash = secrets.hash(stage, user.getId(), value);
                } while (hash.equals(challenge.getCodeHash()));
                challenge.issue(hash, Instant.now().plusSeconds(600));
                codes.save(challenge);
                return value;
            });
            if (code == null) return;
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

    public String verifyOtp(String email, String code) {
        String token = transactions.execute(status -> {
            User user = users.findByEmailForUpdate(email).orElse(null);
            var challenge = verified(user, Stage.PIN, code);
            if (challenge == null) return null;
            String value = secrets.generate(Stage.TOKEN);
            challenge.issue(secrets.hash(Stage.TOKEN, user.getId(), value), Instant.now().plusSeconds(TOKEN_SECONDS));
            return value;
        });
        // Report rejection only after the failure counter has committed.
        if (token == null) throw new BusinessException(ErrorCode.INVALID_PASSWORD_RESET_CODE);
        return token;
    }

    public void reset(String email, String code, String password) {
        reset(email, Stage.LEGACY, code, password);
    }

    public void completeOtp(String email, String resetToken, String password) {
        reset(email, Stage.TOKEN, resetToken, password);
    }

    private void reset(String email, Stage stage, String value, String password) {
        if (PasswordPolicy.exceedsBcryptLimit(password)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        Boolean changed = transactions.execute(status -> {
            User user = users.findByEmailForUpdate(email).orElse(null);
            var challenge = verified(user, stage, value);
            if (challenge == null) return false;
            profiles.replacePassword(user, password);
            codes.delete(challenge);
            return true;
        });
        if (!Boolean.TRUE.equals(changed)) throw new BusinessException(ErrorCode.INVALID_PASSWORD_RESET_CODE);
    }

    // Every issuer and consumer locks the active account first, then its single reset row.
    private PasswordResetCode verified(User user, Stage stage, String value) {
        if (user == null) return null;
        var challenge = codes.findForUpdate(user.getId()).orElse(null);
        if (challenge == null || !challenge.isUsable(Instant.now(), user.getSecurityVersion())) return null;
        String expected = secrets.hash(stage, user.getId(), value);
        if (MessageDigest.isEqual(challenge.getCodeHash().getBytes(StandardCharsets.US_ASCII),
                expected.getBytes(StandardCharsets.US_ASCII))) return challenge;
        challenge.recordFailure();
        return null;
    }

    @PreDestroy
    void stop() {
        deliveries.shutdownNow();
    }
}
