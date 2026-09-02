package com.haazy.org.backend.user.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.user.config.SecurityConfig;
import com.haazy.org.backend.user.dto.AdminUserDto.CreateRequest;
import com.haazy.org.backend.user.dto.AdminUserDto.Response;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.exception.GlobalExceptionHandler;
import com.haazy.org.backend.user.security.JwtAccessDeniedHandler;
import com.haazy.org.backend.user.security.JwtAuthenticationEntryPoint;
import com.haazy.org.backend.user.security.JwtAuthenticationFilter;
import com.haazy.org.backend.user.security.JwtProvider;
import com.haazy.org.backend.user.service.AdminUserService;
import jakarta.servlet.Filter;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringJUnitConfig(classes = AdminUserControllerSecurityTest.TestConfig.class)
@WebAppConfiguration
class AdminUserControllerSecurityTest {

    private static final String SECRET =
            "aGFhenktdGVzdC1qd3Qtc2VjcmV0LWtleS13aXRoLTMydnl0ZXM=";
    private static final String CREATE_BODY = """
            {
              "userId": "managed-user",
              "password": "Password1!",
              "name": "홍길동",
              "nickname": "길동",
              "grade": "SILVER"
            }
            """;
    private static final String UPDATE_BODY = """
            {
              "name": "김관리",
              "nickname": "관리됨",
              "grade": "GOLD"
            }
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private Filter springSecurityFilterChain;

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private JwtProvider jwtProvider;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        reset(adminUserService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void adminCanCreateUser() throws Exception {
        when(adminUserService.create(any(CreateRequest.class))).thenReturn(response());

        mockMvc.perform(post("/auth/admin/add")
                        .header("Authorization", bearerToken(UserGrade.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value("managed-user"));

        verify(adminUserService).create(any(CreateRequest.class));
    }

    @Test
    void regularUserCannotCreateUser() throws Exception {
        mockMvc.perform(post("/auth/admin/add")
                        .header("Authorization", bearerToken(UserGrade.BRONZE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void adminCanGetUserByUserId() throws Exception {
        when(adminUserService.getByUserId("managed-user")).thenReturn(response());

        mockMvc.perform(get("/auth/admin/search/managed-user")
                        .header("Authorization", bearerToken(UserGrade.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("managed-user"));

        verify(adminUserService).getByUserId("managed-user");
    }

    @Test
    void regularUserCannotGetUserByUserId() throws Exception {
        mockMvc.perform(get("/auth/admin/search/managed-user")
                        .header("Authorization", bearerToken(UserGrade.BRONZE)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void adminCanUpdateUser() throws Exception {
        when(adminUserService.update(eq("managed-user"), any(UpdateRequest.class))).thenReturn(response());

        mockMvc.perform(put("/auth/admin/revise/managed-user")
                        .header("Authorization", bearerToken(UserGrade.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value("SILVER"));

        verify(adminUserService).update(eq("managed-user"), any(UpdateRequest.class));
    }

    @Test
    void regularUserCannotUpdateUser() throws Exception {
        mockMvc.perform(put("/auth/admin/revise/managed-user")
                        .header("Authorization", bearerToken(UserGrade.BRONZE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void adminCanDeleteUser() throws Exception {
        mockMvc.perform(delete("/auth/admin/delete/managed-user")
                        .header("Authorization", bearerToken(UserGrade.ADMIN)))
                .andExpect(status().isNoContent());

        verify(adminUserService).delete("managed-user", "requester");
    }

    @Test
    void regularUserCannotDeleteUser() throws Exception {
        mockMvc.perform(delete("/auth/admin/delete/managed-user")
                        .header("Authorization", bearerToken(UserGrade.BRONZE)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void unauthenticatedRequestReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/auth/admin/add")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verifyNoInteractions(adminUserService);
    }

    private String bearerToken(UserGrade grade) {
        User user = User.builder()
                .id(1L)
                .userId("requester")
                .password("encoded-password")
                .name("요청자")
                .nickname("요청자")
                .grade(grade.name())
                .build();
        return "Bearer " + jwtProvider.createAccessToken(user);
    }

    private Response response() {
        return new Response(
                2L,
                "managed-user",
                "홍길동",
                "길동",
                "SILVER",
                LocalDateTime.of(2026, 9, 1, 12, 0)
        );
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({
            SecurityConfig.class,
            AdminUserController.class,
            JwtAuthenticationFilter.class,
            JwtAuthenticationEntryPoint.class,
            JwtAccessDeniedHandler.class,
            GlobalExceptionHandler.class
    })
    static class TestConfig {

        @Bean
        AdminUserService adminUserService() {
            return mock(AdminUserService.class);
        }

        @Bean
        JwtProvider jwtProvider() {
            return new JwtProvider(SECRET, 3_600_000L);
        }
    }
}
