package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class JwtAuthenticationFilterTest {

    private final JwtProvider jwt = new JwtProvider(
            "aGFhenktdGVzdC1qd3Qtc2VjcmV0LWtleS13aXRoLTMydnl0ZXM=", 60_000L);
    private final UserRepository users = mock(UserRepository.class);
    private final AccessSessionValidator sessions = mock(AccessSessionValidator.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwt, users, sessions);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void signedTokenWithDifferentEmailClearsExistingAuthentication() throws Exception {
        var stored = user("current@dgsw.hs.kr", UserGrade.BRONZE);
        when(sessions.findUserWithActiveSession(new JwtPrincipal(1L, "old@dgsw.hs.kr", "BRONZE", 11L)))
                .thenReturn(Optional.of(stored));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("previous", null, List.of()));

        filter.doFilter(requestFor(user("old@dgsw.hs.kr", UserGrade.BRONZE)), new MockHttpServletResponse(),
                (request, response) -> assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(users);
    }

    @Test
    void emailCaseDifferenceIsAcceptedAndThePrincipalUsesDatabaseIdentity() throws Exception {
        var stored = user("current@dgsw.hs.kr", UserGrade.BRONZE);
        when(sessions.findUserWithActiveSession(new JwtPrincipal(1L, "CURRENT@DGSW.HS.KR", "ADMIN", 11L)))
                .thenReturn(Optional.of(stored));

        filter.doFilter(requestFor(user("CURRENT@DGSW.HS.KR", UserGrade.ADMIN)), new MockHttpServletResponse(),
                (request, response) -> {
                    var auth = SecurityContextHolder.getContext().getAuthentication();
                    assertThat(auth.getPrincipal()).isEqualTo(new JwtPrincipal(1L, stored.getEmail(), "BRONZE", 11L));
                    assertThat(auth.getAuthorities()).extracting("authority").containsExactly("ROLE_BRONZE");
                });
        verifyNoInteractions(users);
    }

    private MockHttpServletRequest requestFor(User tokenUser) {
        var request = new MockHttpServletRequest("GET", "/api/users/me");
        request.addHeader("Authorization", "Bearer " + jwt.createAccessToken(tokenUser, 11L));
        return request;
    }

    private User user(String email, UserGrade grade) {
        return User.builder().id(1L).email(email).grade(grade).build();
    }
}
