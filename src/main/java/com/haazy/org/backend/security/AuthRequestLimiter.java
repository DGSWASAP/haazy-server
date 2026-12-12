package com.haazy.org.backend.security;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AuthRequestLimiter {

    private static final long WINDOW_NANOS = Duration.ofMinutes(10).toNanos();

    private final Map<Rule, LinkedHashMap<String, Bucket>> buckets = new EnumMap<>(Rule.class);
    private final Set<String> trustedProxies;
    private final LongSupplier nanoTime;
    private final SharedRequestLimiter shared;

    @Autowired
    public AuthRequestLimiter(@Value("${app.auth.trusted-proxy:}") String trustedProxy, SharedRequestLimiter shared) {
        this(trustedProxy, System::nanoTime, shared);
    }

    public AuthRequestLimiter(String trustedProxy) {
        this(trustedProxy, System::nanoTime, null);
    }

    AuthRequestLimiter(String trustedProxy, LongSupplier nanoTime) {
        this(trustedProxy, nanoTime, null);
    }

    private AuthRequestLimiter(String trustedProxy, LongSupplier nanoTime, SharedRequestLimiter shared) {
        this.shared = shared;
        this.nanoTime = nanoTime;
        this.trustedProxies = IpAddresses.parseTrustedProxies(trustedProxy);
    }

    public void checkEmailSend(HttpServletRequest request) {
        charge(Rule.EMAIL_SEND_IP, clientAddress(request));
    }

    public void checkEmailConfirm(HttpServletRequest request) {
        charge(Rule.EMAIL_CONFIRM_IP, clientAddress(request));
    }

    public void checkPasswordLogin(HttpServletRequest request, String normalizedEmail) {
        String address = clientAddress(request);
        charge(Rule.LOGIN_IP, address);
        charge(Rule.LOGIN_IP_ACCOUNT, address + "/" + normalizedEmail);
    }

    public boolean allowResetSend(HttpServletRequest request, String email) {
        charge(Rule.RESET_SEND_IP, clientAddress(request));
        charge(Rule.RESET_SEND_EMAIL, email);
        return shared.fixedWindow("auth.password-reset.resend", email, 1, Duration.ofMinutes(1));
    }

    public void checkResetConfirm(HttpServletRequest request, String email) {
        charge(Rule.RESET_CONFIRM_IP, clientAddress(request));
        charge(Rule.RESET_CONFIRM_EMAIL, email);
    }

    public void checkPasswordChange(HttpServletRequest request, long userId) {
        charge(Rule.CURRENT_PASSWORD_IP, clientAddress(request));
        charge(Rule.PASSWORD_CHANGE_USER, Long.toString(userId));
    }

    public void checkGoogleLink(HttpServletRequest request, long userId) {
        charge(Rule.CURRENT_PASSWORD_IP, clientAddress(request));
        charge(Rule.GOOGLE_LINK_USER, Long.toString(userId));
    }

    public void checkGoogleLogin(HttpServletRequest request) {
        charge(Rule.GOOGLE_LOGIN_IP, clientAddress(request));
    }

    public void checkTokenRefresh(HttpServletRequest request) {
        charge(Rule.TOKEN_REFRESH_IP, clientAddress(request));
    }

    private void charge(Rule rule, String key) {
        chargeLocally(rule, key);
        if (shared != null && !shared.fixedWindow("auth." + rule.name(), key, rule.limit, Duration.ofMinutes(10))) {
            throw new BusinessException(ErrorCode.AUTH_RATE_LIMITED);
        }
    }

    private synchronized void chargeLocally(Rule rule, String key) {
        long now = nanoTime.getAsLong();
        var scope = buckets.computeIfAbsent(rule, ignored -> new LinkedHashMap<>());
        // Fixed windows expire in insertion order, so only the head needs to be checked.
        while (!scope.isEmpty() && now - scope.firstEntry().getValue().startedAt >= WINDOW_NANOS) {
            scope.pollFirstEntry();
        }

        Bucket bucket = scope.get(key);
        if (bucket == null) {
            if (scope.size() >= rule.capacity) {
                scope.pollFirstEntry();
            }
            bucket = new Bucket(now);
            scope.put(key, bucket);
        }
        if (bucket.requests >= rule.limit) {
            throw new BusinessException(ErrorCode.AUTH_RATE_LIMITED);
        }
        bucket.requests++;
    }

    private String clientAddress(HttpServletRequest request) {
        return IpAddresses.resolveClient(request.getRemoteAddr(), trustedProxies,
                Collections.list(request.getHeaders("X-Real-IP")));
    }

    // Each purpose has its own bounded local bucket and shared DB quota.
    private enum Rule {
        RESET_SEND_IP(30, 2_000),
        RESET_SEND_EMAIL(5, 1_000),
        RESET_CONFIRM_IP(60, 2_000),
        RESET_CONFIRM_EMAIL(15, 1_000),
        EMAIL_SEND_IP(30, 2_000),
        EMAIL_CONFIRM_IP(60, 2_000),
        LOGIN_IP(60, 2_000),
        LOGIN_IP_ACCOUNT(10, 6_000),
        GOOGLE_LOGIN_IP(60, 2_000),
        CURRENT_PASSWORD_IP(60, 2_000),
        PASSWORD_CHANGE_USER(5, 1_000),
        GOOGLE_LINK_USER(5, 1_000),
        TOKEN_REFRESH_IP(120, 2_000);

        private final int limit;
        private final int capacity;

        Rule(int limit, int capacity) {
            this.limit = limit;
            this.capacity = capacity;
        }
    }

    private static class Bucket {
        private final long startedAt;
        private int requests;

        private Bucket(long startedAt) {
            this.startedAt = startedAt;
        }
    }
}
