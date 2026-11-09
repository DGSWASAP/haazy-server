package com.haazy.org.backend.security;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AuthRequestLimiter {

    private static final long WINDOW_NANOS = Duration.ofMinutes(10).toNanos();
    private final Map<Rule, LinkedHashMap<String, Bucket>> buckets = new EnumMap<>(Rule.class);
    private final String trustedProxy;

    public AuthRequestLimiter(@Value("${app.auth.trusted-proxy:}") String trustedProxy) {
        this.trustedProxy = trustedProxy;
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

    public void checkCurrentPassword(HttpServletRequest request, long userId) {
        charge(Rule.CURRENT_PASSWORD_IP, clientAddress(request));
        charge(Rule.CURRENT_PASSWORD_USER, Long.toString(userId));
    }

    public void checkTokenRefresh(HttpServletRequest request) {
        charge(Rule.TOKEN_REFRESH_IP, clientAddress(request));
    }

    private synchronized void charge(Rule rule, String key) {
        long now = System.nanoTime();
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
        String peer = request.getRemoteAddr();
        if (!trustedProxy.isBlank() && trustedProxy.equals(peer)) {
            String forwarded = request.getHeader("X-Real-IP");
            if (forwarded != null && forwarded.length() <= 45
                    && (forwarded.matches("[0-9.]+") && forwarded.contains(".")
                        || forwarded.matches("[0-9a-fA-F:.]+") && forwarded.contains(":"))) {
                try {
                    return InetAddress.getByName(forwarded).getHostAddress();
                } catch (UnknownHostException ignored) {
                    // The proxy must provide one valid address.
                }
            }
        }
        return peer;
    }

    // Keep the total capacity at 20,000 and isolate the high-cardinality login keys.
    private enum Rule {
        EMAIL_SEND_IP(30, 2_000),
        EMAIL_CONFIRM_IP(60, 2_000),
        LOGIN_IP(60, 2_000),
        LOGIN_IP_ACCOUNT(10, 8_000),
        CURRENT_PASSWORD_IP(60, 2_000),
        CURRENT_PASSWORD_USER(10, 2_000),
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
