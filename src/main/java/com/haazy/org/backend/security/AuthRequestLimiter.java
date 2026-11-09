package com.haazy.org.backend.security;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AuthRequestLimiter {

    private static final long WINDOW_NANOS = Duration.ofMinutes(10).toNanos();
    private static final int MAX_BUCKETS = 20_000;
    private final Map<String, Bucket> buckets = new HashMap<>();
    private final String trustedProxy;
    private long lastCleanup = System.nanoTime();

    public AuthRequestLimiter(@Value("${app.auth.trusted-proxy:}") String trustedProxy) {
        this.trustedProxy = trustedProxy;
    }

    public void checkEmailSend(HttpServletRequest request) {
        charge("mail-ip:" + clientAddress(request), 30);
    }

    public void checkPasswordLogin(HttpServletRequest request, String normalizedEmail) {
        String address = clientAddress(request);
        charge("login-ip:" + address, 60);
        charge("login-ip-account:" + address + "/" + normalizedEmail, 10);
    }

    private synchronized void charge(String key, int limit) {
        long now = System.nanoTime();
        if (now - lastCleanup >= WINDOW_NANOS) {
            buckets.values().removeIf(bucket -> now - bucket.startedAt >= WINDOW_NANOS);
            lastCleanup = now;
        }
        Bucket bucket = buckets.get(key);
        if (bucket == null) {
            if (buckets.size() >= MAX_BUCKETS) {
                throw new BusinessException(ErrorCode.AUTH_RATE_LIMITED);
            }
            bucket = new Bucket(now);
            buckets.put(key, bucket);
        } else if (now - bucket.startedAt >= WINDOW_NANOS) {
            bucket.startedAt = now;
            bucket.requests = 0;
        }
        if (bucket.requests >= limit) {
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

    private static class Bucket {
        private long startedAt;
        private int requests;

        private Bucket(long startedAt) {
            this.startedAt = startedAt;
        }
    }
}
