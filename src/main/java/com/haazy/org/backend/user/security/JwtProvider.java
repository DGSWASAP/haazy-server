package com.haazy.org.backend.user.security;

import com.haazy.org.backend.user.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class JwtProvider {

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
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusMillis(accessTokenExpiration);

        return Jwts.builder()
                .subject(user.getLoginId())
                .claim("id", user.getId())
                .claim("login_id", user.getLoginId())
                .claim("grade", user.getGrade())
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
        Object idClaim = claims.get("id");
        String loginId = claims.get("login_id", String.class);
        String grade = claims.get("grade", String.class);
        if (!(idClaim instanceof Number id) || loginId == null || grade == null) {
            throw new MalformedJwtException("필수 사용자 클레임이 없습니다.");
        }
        return new JwtPrincipal(id.longValue(), loginId, grade);
    }

    public long getAccessTokenExpirationSeconds() {
        return accessTokenExpiration / 1000;
    }
}
