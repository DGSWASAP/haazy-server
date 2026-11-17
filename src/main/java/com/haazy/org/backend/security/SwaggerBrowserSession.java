package com.haazy.org.backend.security;

import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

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
    // Browsers such as Safari do not store Secure cookies from http://localhost.
    static final String LOCAL_HTTP_COOKIE_NAME = "haazy-swagger-local";
    static final String LOGIN_PATH = "/account/index.html?view=swagger";
    private static final Set<String> LOOPBACK_ADDRESSES = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");
    private static final RequestMatcher UI_ENTRY = new OrRequestMatcher(
            pathPattern(HttpMethod.GET, "/swagger-ui.html"),
            pathPattern(HttpMethod.GET, "/swagger-ui/index.html"));

    private final JwtProvider jwtProvider;
    private final UserRepository users;

    @PostMapping(SESSION_PATH)
    public ResponseEntity<Void> open(@AuthenticationPrincipal JwtPrincipal principal, HttpServletRequest request) {
        // The filter has already verified the bearer token; build the cookie from current account data.
        User user = users.findById(principal.id())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        String token = jwtProvider.createSwaggerToken(user);
        // Only a plain-http request to this computer gets a non-Secure cookie. A deployed server
        // behind a TLS proxy also sees plain http, but its Host is the public domain.
        boolean localHttp = !request.isSecure() && isLoopback(request);
        ResponseCookie cookie = ResponseCookie.from(localHttp ? LOCAL_HTTP_COOKIE_NAME : COOKIE_NAME, token)
                .secure(!localHttp)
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
        return JwtAuthenticationFilter.bearerToken(request.getHeader(HttpHeaders.AUTHORIZATION)) == null
                && accept != null && accept.contains(MediaType.TEXT_HTML_VALUE)
                && UI_ENTRY.matches(request);
    }

    public static boolean isLocalDocumentation(HttpServletRequest request) {
        return isDocumentationRead(request) && isLoopback(request);
    }

    // The Host check also rejects DNS rebinding and proxies that forward a public Host name.
    private static boolean isLoopback(HttpServletRequest request) {
        String host = request.getServerName();
        return LOOPBACK_ADDRESSES.contains(request.getLocalAddr())
                && LOOPBACK_ADDRESSES.contains(request.getRemoteAddr())
                && ("localhost".equalsIgnoreCase(host) || LOOPBACK_ADDRESSES.contains(host) || "[::1]".equals(host));
    }

    static String cookieToken(HttpServletRequest request) {
        if (!isDocumentationRead(request)) {
            return null;
        }
        Cookie cookie = WebUtils.getCookie(request, COOKIE_NAME);
        if (cookie == null && isLoopback(request)) {
            cookie = WebUtils.getCookie(request, LOCAL_HTTP_COOKIE_NAME);
        }
        return cookie == null ? null : cookie.getValue();
    }

    private static boolean isDocumentationRead(HttpServletRequest request) {
        String method = request.getMethod();
        return (HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method))
                && DOCUMENTATION.matches(request);
    }
}
