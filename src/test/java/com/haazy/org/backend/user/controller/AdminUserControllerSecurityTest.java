package com.haazy.org.backend.user.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.config.SecurityConfig;
import com.haazy.org.backend.user.dto.AdminUserDto.CreateRequest;
import com.haazy.org.backend.user.dto.AdminUserDto.Response;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.exception.GlobalExceptionHandler;
import com.haazy.org.backend.security.JwtAccessDeniedHandler;
import com.haazy.org.backend.security.JwtAuthenticationEntryPoint;
import com.haazy.org.backend.security.JwtAuthenticationFilter;
import com.haazy.org.backend.security.AccessSessionValidator;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.security.UserSecurityChanged;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.chat.service.ChatAccountAnonymizer;
import com.haazy.org.backend.user.service.AdminUserService;
import jakarta.servlet.Filter;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.json.JsonMapper;

@SpringJUnitConfig(classes = AdminUserControllerSecurityTest.TestConfig.class)
@WebAppConfiguration
class AdminUserControllerSecurityTest {

    private static final String SECRET =
            "aGFhenktdGVzdC1qd3Qtc2VjcmV0LWtleS13aXRoLTMydnl0ZXM=";
    private static final String CREATE_BODY = """
            {
              "email": "managed@example.com",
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

    @Autowired
    private UserRepository userRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        reset(adminUserService);
        reset(userRepository);
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void adminCanCreateUser() throws Exception {
        when(adminUserService.create(any(CreateRequest.class))).thenReturn(response());

        mockMvc.perform(post("/auth/admin/users")
                        .header("Authorization", bearerToken(UserGrade.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("managed@example.com"));

        verify(adminUserService).create(any(CreateRequest.class));
    }

    @Test
    void regularUserCannotCreateUser() throws Exception {
        mockMvc.perform(post("/auth/admin/users")
                        .header("Authorization", bearerToken(UserGrade.BRONZE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void downgradedAdminTokenCannotCreateUser() throws Exception {
        String token = jwtProvider.createAccessToken(user(UserGrade.ADMIN));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(UserGrade.BRONZE)));

        mockMvc.perform(post("/auth/admin/users")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void deletedUserTokenCannotCreateUser() throws Exception {
        String token = jwtProvider.createAccessToken(user(UserGrade.ADMIN));
        when(userRepository.findById(1L)).thenReturn(Optional.empty());

        mockMvc.perform(post("/auth/admin/users")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void adminCanGetUserByEmail() throws Exception {
        when(adminUserService.getByEmail("managed@example.com")).thenReturn(response());

        mockMvc.perform(get("/auth/admin/users/managed@example.com")
                        .header("Authorization", bearerToken(UserGrade.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("managed@example.com"));

        verify(adminUserService).getByEmail("managed@example.com");
    }

    @Test
    void regularUserCannotGetUserByEmail() throws Exception {
        mockMvc.perform(get("/auth/admin/users/managed@example.com")
                        .header("Authorization", bearerToken(UserGrade.BRONZE)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void adminCanUpdateUser() throws Exception {
        when(adminUserService.update(eq("managed@example.com"), any(UpdateRequest.class))).thenReturn(response());

        mockMvc.perform(patch("/auth/admin/users/managed@example.com")
                        .header("Authorization", bearerToken(UserGrade.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grade").value("SILVER"));

        verify(adminUserService).update(eq("managed@example.com"), any(UpdateRequest.class));
    }

    @Test
    void regularUserCannotUpdateUser() throws Exception {
        mockMvc.perform(patch("/auth/admin/users/managed@example.com")
                        .header("Authorization", bearerToken(UserGrade.BRONZE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(UPDATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void adminCanDeleteUserAndPublishesSecurityEvent() throws Exception {
        User target = User.builder().id(2L).email("managed@example.com").build();
        when(userRepository.findByEmailForUpdate(target.getEmail())).thenReturn(Optional.of(target));
        var events = mock(ApplicationEventPublisher.class);
        var service = new AdminUserService(userRepository, context.getBean(PasswordEncoder.class), events,
                mock(com.haazy.org.backend.point.repository.ErrandPointHoldRepository.class),
                mock(ChatAccountAnonymizer.class));
        doAnswer(invocation -> {
            service.delete(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(adminUserService).delete(target.getEmail(), 1L);

        mockMvc.perform(delete("/auth/admin/users/managed@example.com")
                        .header("Authorization", bearerToken(UserGrade.ADMIN)))
                .andExpect(status().isNoContent());

        verify(userRepository).delete(target);
        verify(events).publishEvent(new UserSecurityChanged(target.getId(), Long.MAX_VALUE));
    }

    @Test
    void regularUserCannotDeleteUser() throws Exception {
        mockMvc.perform(delete("/auth/admin/users/managed@example.com")
                        .header("Authorization", bearerToken(UserGrade.BRONZE)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(adminUserService);
    }

    @Test
    void unauthenticatedRequestReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/auth/admin/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verifyNoInteractions(adminUserService);
    }

    private String bearerToken(UserGrade grade) {
        User user = user(grade);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        return "Bearer " + jwtProvider.createAccessToken(user);
    }

    private User user(UserGrade grade) {
        return User.builder()
                .id(1L)
                .email("requester@example.com")
                .password("encoded-password")
                .name("요청자")
                .nickname("요청자")
                .grade(grade)
                .build();
    }

    private Response response() {
        return new Response(
                2L,
                "managed@example.com",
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
        JsonMapper jsonMapper() {
            return JsonMapper.builder().build();
        }

        @Bean
        AccessSessionValidator accessSessionValidator() {
            return new AccessSessionValidator(null, true);
        }

        @Bean
        AdminUserService adminUserService() {
            return mock(AdminUserService.class);
        }

        @Bean
        JwtProvider jwtProvider() {
            return new JwtProvider(SECRET, 3_600_000L);
        }

        @Bean
        UserRepository userRepository() {
            return mock(UserRepository.class);
        }
    }
}
