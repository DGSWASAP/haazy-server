package com.haazy.org.backend.security;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AuthRequestLimiter {

    private static final long WINDOW_NANOS = Duration.ofMinutes(10).toNanos();
    private static final String IPV4_OCTET = "(?:25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])";
    private static final Pattern IPV4_LITERAL = Pattern.compile(IPV4_OCTET + "(?:\\." + IPV4_OCTET + "){3}");
    private static final Pattern IPV6_CHARACTERS = Pattern.compile("[0-9a-fA-F:.]+");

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
        this.trustedProxies = Arrays.stream(trustedProxy.split(","))
                .map(String::strip)
                .filter(address -> !address.isEmpty())
                .map(address -> {
                    String normalized = normalizeIpLiteral(address);
                    if (normalized == null) {
                        throw new IllegalArgumentException("AUTH_TRUSTED_PROXY must contain only IP literals");
                    }
                    return normalized;
                })
                .collect(Collectors.toUnmodifiableSet());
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
        String peer = request.getRemoteAddr();
        String normalizedPeer = normalizeIpLiteral(peer);
        if (normalizedPeer == null) {
            return peer;
        }
        if (trustedProxies.contains(normalizedPeer)) {
            var forwardedHeaders = request.getHeaders("X-Real-IP");
            if (forwardedHeaders.hasMoreElements()) {
                String forwarded = normalizeIpLiteral(forwardedHeaders.nextElement());
                if (forwarded != null && !forwardedHeaders.hasMoreElements()) {
                    return forwarded;
                }
            }
        }
        return normalizedPeer;
    }

    private static String normalizeIpLiteral(String address) {
        if (address == null || address.length() > 45) {
            return null;
        }
        int colon = address.lastIndexOf(':');
        if (colon < 0) {
            return IPV4_LITERAL.matcher(address).matches() ? address : null;
        }
        if (!IPV6_CHARACTERS.matcher(address).matches()
                || (address.indexOf('.') >= 0 && !IPV4_LITERAL.matcher(address.substring(colon + 1)).matches())) {
            return null;
        }
        try {
            return InetAddress.getByName(address).getHostAddress();
        } catch (UnknownHostException ignored) {
            return null;
        }
    }

    // Keep the total capacity at 20,000 and isolate the high-cardinality login keys.
    private enum Rule {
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
