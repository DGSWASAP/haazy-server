package com.haazy.org.backend.user.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import org.springframework.http.MediaType;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.dto.UserDto.LoginRequest;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.config.CorsConfig;
import com.haazy.org.backend.config.SecurityConfig;
import com.haazy.org.backend.exception.GlobalExceptionHandler;
import com.haazy.org.backend.security.JwtAccessDeniedHandler;
import com.haazy.org.backend.security.JwtAuthenticationEntryPoint;
import com.haazy.org.backend.security.JwtAuthenticationFilter;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.dto.UserDto.RegistrationStatusResponse;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.UserService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringJUnitConfig(classes = UserControllerSecurityTest.TestConfig.class)
@WebAppConfiguration
class UserControllerSecurityTest {

    @Test
    void signupCannotBypassEmailVerification() throws Exception {
        mockMvc.perform(post("/auth/user/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"attacker@gmail.com","password":"Password1!","name":"이름","nickname":"별명"}
                                """))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(userService);
    }

    @Test
    void googleLoginReturnsUnauthorizedForInvalidGoogleToken() throws Exception {
        when(userService.googleLogin(any()))
                .thenThrow(new BusinessException(
                        ErrorCode.INVALID_GOOGLE_TOKEN));
        mockMvc.perform(post("/auth/user/google-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"googleIdToken":"invalid"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_GOOGLE_TOKEN"));
    }

    @Test
    void emailVerificationEndpointsArePublic() throws Exception {
        mockMvc.perform(post("/auth/user/email-verification/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"haazy@dgsw.hs.kr\"}"))
                .andExpect(status().isAccepted());

        when(userService.confirmEmailVerification(any())).thenReturn(
                new com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmResponse("token", 900));
        mockMvc.perform(post("/auth/user/email-verification/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"haazy@dgsw.hs.kr\",\"code\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationToken").value("token"));
    }

    @Test
    void loginAcceptsEmail() throws Exception {
        var request = new LoginRequest("haazy@gmail.com", "Password1!");
        when(userService.login(request)).thenReturn(
                new TokenResponse("access-token", "Bearer", 3600, "refresh-token"));
        mockMvc.perform(post("/auth/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"haazy@gmail.com\",\"password\":\"Password1!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-token"));
    }

    @Autowired
    private Filter springSecurityFilterChain;

    @Autowired
    private UserService userService;

    private NaverOAuthClient naverOAuthClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        reset(userService);
        naverOAuthClient = mock(NaverOAuthClient.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new UserController(userService, naverOAuthClient),
                        new AuthPageConfigController("test-client.apps.googleusercontent.com"))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void naverSdkTokenCanBeExchangedForServiceToken() throws Exception {
        var identity = new NaverOAuthClient.VerifiedIdentity("naver-sub", "haazy@naver.com");
        when(naverOAuthClient.verifyAccessToken("naver-access-token")).thenReturn(identity);
        when(userService.naverLogin(identity)).thenReturn(
                new TokenResponse("service-access-token", "Bearer", 3600, "refresh-token"));

        mockMvc.perform(post("/auth/user/naver-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"naverAccessToken\":\"naver-access-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("service-access-token"));
    }

    @Test
    void googleConfigIsPublicAndDoesNotCache() throws Exception {
        mockMvc.perform(get("/auth/user/google-config"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.clientId").value("test-client.apps.googleusercontent.com"))
                .andExpect(jsonPath("$.clientSecret").doesNotExist());
        verifyNoInteractions(userService);
    }

    @Test
    void unrelatedEndpointsStillRequireAuthentication() throws Exception {
        mockMvc.perform(get("/account/private"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/auth/admin/users/someone"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registrationStatusIsAvailableWithoutAuthentication() throws Exception {
        when(userService.getRegistrationStatus("haazy@example.com"))
                .thenReturn(new RegistrationStatusResponse(true));

        mockMvc.perform(get("/auth/user/check-email")
                        .queryParam("email", "haazy@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registered").value(true));

        verify(userService).getRegistrationStatus("haazy@example.com");
    }

    @Test
    void registrationStatusRejectsMissingEmail() throws Exception {
        mockMvc.perform(get("/auth/user/check-email"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.path").value("/auth/user/check-email"));

        verifyNoInteractions(userService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid", "", "   "})
    void registrationStatusRejectsInvalidEmail(String email) throws Exception {
        mockMvc.perform(get("/auth/user/check-email").queryParam("email", email))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(userService);
    }

    @Test
    void registrationStatusRejectsEmailLongerThan254Characters() throws Exception {
        String email = "a".repeat(64) + "@" + "b".repeat(63) + "."
                + "c".repeat(63) + "." + "d".repeat(58) + ".com";
        mockMvc.perform(get("/auth/user/check-email").queryParam("email", email))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(userService);
    }

    @Test
    void registrationStatusAllowsConfiguredOrigin() throws Exception {
        when(userService.getRegistrationStatus("haazy@example.com"))
                .thenReturn(new RegistrationStatusResponse(true));

        mockMvc.perform(get("/auth/user/check-email")
                        .queryParam("email", "haazy@example.com")
                        .header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void preflightRequestAllowsConfiguredOriginAndMethod() throws Exception {
        mockMvc.perform(options("/auth/user/check-email")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Methods", "GET,POST,PUT,PATCH,DELETE,OPTIONS"));
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({
            SecurityConfig.class,
            CorsConfig.class,
            JwtAuthenticationFilter.class,
            JwtAuthenticationEntryPoint.class,
            JwtAccessDeniedHandler.class,
    })
    static class TestConfig {

        @Bean
        UserService userService() {
            return mock(UserService.class);
        }

        @Bean
        JwtProvider jwtProvider() {
            return mock(JwtProvider.class);
        }

        @Bean
        UserRepository userRepository() {
            return mock(UserRepository.class);
        }
    }
}
