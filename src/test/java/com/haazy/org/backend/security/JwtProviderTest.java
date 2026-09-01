package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.security.JwtPrincipal;
import com.haazy.org.backend.user.security.JwtProvider;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

class JwtProviderTest {

    private static final String SECRET =
            "aGFhenktdGVzdC1qd3Qtc2VjcmV0LWtleS13aXRoLTMydnl0ZXM=";

    @Test
    void accessTokenContainsRequiredUserClaims() {
        JwtProvider jwtProvider = new JwtProvider(SECRET, 3_600_000L);
        User user = User.builder()
                .id(7L)
                .loginId("haazy")
                .password("encoded-password")
                .name("홍길동")
                .nickname("길동")
                .grade("USER")
                .build();

        String token = jwtProvider.createAccessToken(user);
        Claims claims = jwtProvider.parseClaims(token);
        JwtPrincipal principal = jwtProvider.getPrincipal(claims);

        assertThat(principal.id()).isEqualTo(7L);
        assertThat(principal.loginId()).isEqualTo("haazy");
        assertThat(principal.grade()).isEqualTo("USER");
        assertThat(claims.getSubject()).isEqualTo("haazy");
        assertThat(claims.getExpiration()).isAfter(claims.getIssuedAt());
    }
}
