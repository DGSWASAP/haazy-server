package com.haazy.org.backend.config;

import com.haazy.org.backend.security.JwtAccessDeniedHandler;
import com.haazy.org.backend.security.JwtAuthenticationEntryPoint;
import com.haazy.org.backend.security.JwtAuthenticationFilter;
import com.haazy.org.backend.security.SwaggerBrowserSession;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    private final JwtAccessDeniedHandler jwtAccessDeniedHandler;

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            // Local and development servers only. Production keeps the administrator login.
            @Value("${app.swagger.public-access:false}") boolean publicSwagger
    ) throws Exception {
        return http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .formLogin(formLogin -> formLogin.disable())
                .httpBasic(httpBasic -> httpBasic.disable())
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exception ->
                        exception
                                .authenticationEntryPoint(jwtAuthenticationEntryPoint)
                                .accessDeniedHandler(jwtAccessDeniedHandler))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(
                                "/api/info/public",
                                "/account/index.html",
                                "/account/auth.js",
                                "/account/auth.css",
                                "/auth/user/google-config",
                                "/auth/user/email-verification/send",
                                "/auth/user/email-verification/confirm",
                                "/auth/user/google-login",
                                "/auth/user/signup",
                                "/auth/user/login",
                                "/auth/user/refresh",
                                "/auth/user/logout"
                        ).permitAll()
                        .requestMatchers(HttpMethod.POST, SwaggerBrowserSession.SESSION_PATH).hasRole("ADMIN")
                        .requestMatchers(request -> publicSwagger && SwaggerBrowserSession.isDocumentationRead(request))
                        .permitAll()
                        .requestMatchers(SwaggerBrowserSession.DOCUMENTATION)
                        .hasRole("ADMIN")
                        // WebSocket 핸드셰이크 엔드포인트는 HTTP 레벨 인증 대신 STOMP CONNECT 시 토큰 검증
                        .requestMatchers("/ws/**", "/ws", "/ws-sockjs", "/ws-sockjs/**").permitAll()
                        .requestMatchers("/api/admin/inquiries/**", "/api/admin/reports/**").hasRole("ADMIN")
                        .requestMatchers("/auth/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
