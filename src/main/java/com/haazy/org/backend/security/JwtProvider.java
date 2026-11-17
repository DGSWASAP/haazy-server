package com.haazy.org.backend.security;

import com.haazy.org.backend.user.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class JwtProvider {

    static final Duration SWAGGER_TOKEN_VALIDITY = Duration.ofMinutes(15);
    private static final String SWAGGER_SUBJECT = "swagger-browser";
    private static final String WITHDRAWAL_SUBJECT = "account-withdrawal";
    private static final Duration WITHDRAWAL_CONFIRMATION_VALIDITY = Duration.ofMinutes(5);

    private final SecretKey secretKey;
    private final long accessTokenExpiration;

    public JwtProvider(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-token-expiration}") long accessTokenExpiration
    ) {
        this.secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
        this.accessTokenExpiration = accessTokenExpiration;
    }

    public String createAccessToken(User user) {
        return createAccessToken(user, null);
    }

    public String createAccessToken(User user, Long sessionId) {
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusMillis(accessTokenExpiration);

        return Jwts.builder()
                .subject(user.getEmail())
                .claim("id", user.getId())
                .claim("email", user.getEmail())
                .claim("grade", user.getGrade().name())
                .claim("sv", user.getSecurityVersion())
                .claim("sid", sessionId)
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .signWith(secretKey)
                .compact();
    }

    public Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public JwtPrincipal getPrincipal(Claims claims) {
        return readPrincipal(claims, "id");
    }

    String createSwaggerToken(String accessToken) {
        Claims access = parseClaims(accessToken);
        JwtPrincipal principal = getPrincipal(access);
        Instant limit = Instant.now().plus(SWAGGER_TOKEN_VALIDITY);
        Instant expiresAt = access.getExpiration().toInstant();
        // The distinct user-ID claim prevents use as a regular API or WebSocket access token.
        // No session ID: the browser revokes its login session right after this cookie is issued,
        // so Swagger logins do not use up the account's active session slots. The security
        // version still ends the cookie on password changes, grade changes and withdrawal.
        return Jwts.builder()
                .subject(SWAGGER_SUBJECT)
                .claim("uid", principal.id())
                .claim("email", principal.email())
                .claim("grade", principal.grade())
                .claim("sv", access.get("sv"))
                .expiration(Date.from(expiresAt.isBefore(limit) ? expiresAt : limit))
                .signWith(secretKey)
                .compact();
    }

    JwtPrincipal getSwaggerPrincipal(Claims claims) {
        if (!SWAGGER_SUBJECT.equals(claims.getSubject())) {
            throw new MalformedJwtException("Swagger 인증 토큰이 아닙니다.");
        }
        return readPrincipal(claims, "uid");
    }

    private JwtPrincipal readPrincipal(Claims claims, String idClaimName) {
        Object idClaim = claims.get(idClaimName);
        String email = claims.get("email", String.class);
        if (email == null) {
            // 컬럼명 변경 전에 발급한 JWT도 만료 시점까지 허용한다.
            email = claims.get("user_id", String.class);
        }
        String grade = claims.get("grade", String.class);
        if (!(idClaim instanceof Number id) || email == null || grade == null) {
            throw new MalformedJwtException("필수 사용자 클레임이 없습니다.");
        }
        Number sessionId = claims.get("sid", Number.class);
        return new JwtPrincipal(id.longValue(), email, grade, sessionId == null ? null : sessionId.longValue());
    }

    public boolean matchesSecurityVersion(Claims claims, User user) {
        Number version = claims.get("sv", Number.class);
        return !user.isWithdrawn() && claims.getExpiration() != null
                && (version == null ? 0 : version.longValue()) == user.getSecurityVersion();
    }

    public String createWithdrawalConfirmation(User user, Long sessionId, long pointBalance) {
        return Jwts.builder()
                .subject(WITHDRAWAL_SUBJECT)
                .claim("uid", user.getId())
                .claim("sv", user.getSecurityVersion())
                .claim("sid", sessionId)
                .claim("balance", pointBalance)
                .expiration(Date.from(Instant.now().plus(WITHDRAWAL_CONFIRMATION_VALIDITY)))
                .signWith(secretKey)
                .compact();
    }

    public boolean matchesWithdrawalConfirmation(String token, User user, Long sessionId, long pointBalance) {
        try {
            Claims claims = parseClaims(token);
            return WITHDRAWAL_SUBJECT.equals(claims.getSubject())
                    && claims.getExpiration() != null
                    && Objects.equals(user.getId(), claims.get("uid", Long.class))
                    && Objects.equals(user.getSecurityVersion(), claims.get("sv", Long.class))
                    && Objects.equals(sessionId, claims.get("sid", Long.class))
                    && Objects.equals(pointBalance, claims.get("balance", Long.class));
        } catch (JwtException | IllegalArgumentException exception) {
            return false;
        }
    }

    public long getAccessTokenExpirationSeconds() {
        return accessTokenExpiration / 1000;
    }
}
