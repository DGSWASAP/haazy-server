package com.haazy.org.backend.security;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtProvider jwtProvider;
    private final UserRepository userRepository;
    private final AccessSessionValidator accessSessions;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        String bearer = bearerToken(authorization);
        // Swagger UI, proxies or browser extensions may send an empty or non-Bearer header.
        String browserToken = bearer == null ? SwaggerBrowserSession.cookieToken(request) : null;
        String token = bearer == null ? browserToken : bearer;

        if (token != null) {
            try {
                Claims claims = jwtProvider.parseClaims(token);
                JwtPrincipal tokenPrincipal = browserToken == null
                        ? jwtProvider.getPrincipal(claims)
                        : jwtProvider.getSwaggerPrincipal(claims);
                User user = userRepository.findById(tokenPrincipal.id()).orElse(null);
                if (user != null && tokenPrincipal.email().equalsIgnoreCase(user.getEmail())
                        && jwtProvider.matchesSecurityVersion(claims, user)
                        && (browserToken != null || accessSessions.isActive(tokenPrincipal))) {
                    JwtPrincipal principal = new JwtPrincipal(
                            user.getId(), user.getEmail(), user.getGrade().name(), tokenPrincipal.sessionId());
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(
                                    principal,
                                    null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + principal.grade()))
                            );
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } else {
                    SecurityContextHolder.clearContext();
                }
            } catch (JwtException | IllegalArgumentException exception) {
                SecurityContextHolder.clearContext();
            }
        }

        filterChain.doFilter(request, response);
    }

    static String bearerToken(String authorization) {
        if (!StringUtils.hasText(authorization) || !authorization.startsWith(BEARER_PREFIX)) {
            return null;
        }
        return authorization.substring(BEARER_PREFIX.length()).trim();
    }
}
