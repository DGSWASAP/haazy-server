package com.haazy.org.backend.user.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmResponse;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;
import com.haazy.org.backend.user.service.UserProfileService;
import com.haazy.org.backend.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:auth-rate-limit;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class AuthRateLimitIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private JwtProvider jwtProvider;
    @Autowired private UserRepository users;
    @MockitoBean private UserService userService;
    @MockitoBean private UserProfileService profiles;
    @MockitoBean private RefreshSessionService sessions;

    @Test
    void emailConfirmationIsLimitedBeforeCallingTheService() throws Exception {
        when(userService.confirmEmailVerification(any()))
                .thenReturn(new EmailVerificationConfirmResponse("signup-token", 900));
        var request = post("/auth/user/email-verification/confirm").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"member@dgsw.hs.kr","code":"123456"}
                        """);
        expectLimitAfter(request, 60, 200);
        verify(userService, times(60)).confirmEmailVerification(any());
    }

    @Test
    void googleLoginIsLimitedBeforeCallingTheService() throws Exception {
        when(userService.googleLogin(any())).thenReturn(new TokenResponse("access", "Bearer", 3600, "refresh"));
        var request = post("/auth/user/google-login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"googleIdToken\":\"google-token\"}");
        expectLimitAfter(request, 60, 200);
        verify(userService, times(60)).googleLogin(any());
    }

    @Test
    void refreshIsLimitedBeforeCallingTheService() throws Exception {
        String token = "a".repeat(43);
        when(sessions.refresh(token)).thenReturn(new TokenResponse("access", "Bearer", 3600, "refresh"));
        var request = post("/auth/user/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + token + "\"}");
        expectLimitAfter(request, 120, 200);
        verify(sessions, times(120)).refresh(token);
    }

    @Test
    void passwordChangeAndGoogleLinkShareTheSameLimit() throws Exception {
        User user = users.save(User.builder().email("rate-limit@dgsw.hs.kr").password("unused")
                .name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());
        String bearer = "Bearer " + jwtProvider.createAccessToken(user);
        var passwordChange = patch("/api/users/me/password")
                .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currentPassword":"Password1!","newPassword":"Password2!"}
                        """);
        for (int i = 0; i < 10; i++) {
            mvc.perform(passwordChange).andExpect(status().isNoContent());
        }
        mvc.perform(post("/api/users/me/social/google")
                        .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"Password1!","googleIdToken":"google-token"}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_RATE_LIMITED"));
        mvc.perform(passwordChange).andExpect(status().isTooManyRequests());
        verify(profiles, times(10)).changePassword(eq(user.getId()), any());
        verify(userService, never()).linkGoogle(eq(user.getId()), any(), any());
    }

    private void expectLimitAfter(MockHttpServletRequestBuilder request, int limit, int success) throws Exception {
        for (int i = 0; i < limit; i++) {
            mvc.perform(request).andExpect(status().is(success));
        }
        mvc.perform(request).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_RATE_LIMITED"));
    }
}
