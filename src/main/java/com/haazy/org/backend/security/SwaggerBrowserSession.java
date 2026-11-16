package com.haazy.org.backend.security;

import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import io.jsonwebtoken.JwtException;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@Hidden
@RestController
@RequiredArgsConstructor
public class SwaggerBrowserSession {

    public static final String SESSION_PATH = "/account/swagger-session";
    public static final RequestMatcher DOCUMENTATION = new OrRequestMatcher(
            pathPattern("/swagger-ui.html"),
            pathPattern("/swagger-ui/**"),
            pathPattern("/v3/api-docs.yaml"),
            pathPattern("/v3/api-docs/**"));

    static final String COOKIE_NAME = "__Host-haazy-swagger";
    static final String LOGIN_PATH = "/account/index.html?view=swagger";
    private static final Set<String> LOOPBACK_ADDRESSES = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");
    private static final RequestMatcher UI_ENTRY = new OrRequestMatcher(
            pathPattern(HttpMethod.GET, "/swagger-ui.html"),
            pathPattern(HttpMethod.GET, "/swagger-ui/index.html"));

    private final JwtProvider jwtProvider;

    @PostMapping(SESSION_PATH)
    public ResponseEntity<Void> open(@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        String token;
        try {
            token = jwtProvider.createSwaggerToken(JwtAuthenticationFilter.bearerToken(authorization));
        } catch (JwtException | IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, token)
                .secure(true)
                .httpOnly(true)
                .sameSite("Strict")
                .path("/")
                .maxAge(JwtProvider.SWAGGER_TOKEN_VALIDITY)
                .build();
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .build();
    }

    static boolean isPageNavigation(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return request.getHeader(HttpHeaders.AUTHORIZATION) == null
                && accept != null && accept.contains(MediaType.TEXT_HTML_VALUE)
                && UI_ENTRY.matches(request);
    }

    public static boolean isLocalDocumentation(HttpServletRequest request) {
        String host = request.getServerName();
        return isDocumentationRead(request)
                && LOOPBACK_ADDRESSES.contains(request.getLocalAddr())
                && LOOPBACK_ADDRESSES.contains(request.getRemoteAddr())
                && ("localhost".equalsIgnoreCase(host) || LOOPBACK_ADDRESSES.contains(host) || "[::1]".equals(host));
    }

    static String cookieToken(HttpServletRequest request) {
        if (!isDocumentationRead(request)) {
            return null;
        }
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_NAME.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private static boolean isDocumentationRead(HttpServletRequest request) {
        String method = request.getMethod();
        return (HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method))
                && DOCUMENTATION.matches(request);
    }
}
