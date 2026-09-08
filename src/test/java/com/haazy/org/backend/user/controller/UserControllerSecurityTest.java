package com.haazy.org.backend.user.controller;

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
import com.haazy.org.backend.user.dto.UserDto.RegistrationStatusResponse;
import com.haazy.org.backend.user.service.UserService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

    @Autowired
    private Filter springSecurityFilterChain;

    @Autowired
    private UserService userService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        reset(userService);
        mockMvc = MockMvcBuilders.standaloneSetup(new UserController(userService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void registrationStatusIsAvailableWithoutAuthentication() throws Exception {
        when(userService.getRegistrationStatus("haazy"))
                .thenReturn(new RegistrationStatusResponse(true));

        mockMvc.perform(get("/auth/user/test")
                        .queryParam("userId", "haazy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registered").value(true));

        verify(userService).getRegistrationStatus("haazy");
    }

    @Test
    void registrationStatusAllowsConfiguredOrigin() throws Exception {
        when(userService.getRegistrationStatus("haazy"))
                .thenReturn(new RegistrationStatusResponse(true));

        mockMvc.perform(get("/auth/user/test")
                        .queryParam("userId", "haazy")
                        .header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void preflightRequestAllowsConfiguredOriginAndMethod() throws Exception {
        mockMvc.perform(options("/auth/user/test")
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
    }
}
