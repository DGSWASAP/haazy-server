package com.haazy.org.backend.user.controller;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.service.UserService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth/user/naver")
@RequiredArgsConstructor
@Slf4j
public class NaverAuthController {

    private static final String STATE_COOKIE = "HAAZY_NAVER_STATE";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final NaverOAuthClient naverOAuthClient;
    private final UserService userService;
    private final ObjectMapper objectMapper;

    @Value("${cors.allowed-origins:http://localhost:3000}")
    private String allowedOrigins;

    @GetMapping("/config")
    public ResponseEntity<NaverConfig> config() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new NaverConfig(naverOAuthClient.isConfigured()));
    }

    @GetMapping("/start")
    public ResponseEntity<Void> start(HttpServletRequest request) {
        String state = randomState();
        ResponseCookie cookie = ResponseCookie.from(STATE_COOKIE, state)
                .httpOnly(true).secure(isHttps(request)).sameSite("Lax")
                .path("/auth/user/naver").maxAge(Duration.ofMinutes(5)).build();
        return ResponseEntity.status(302)
                .location(URI.create(naverOAuthClient.authorizationUrl(state)))
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping(value = "/callback", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> callback(
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String error,
            HttpServletRequest request
    ) {
        ErrorCode failure = null;
        TokenResponse token = null;
        try {
            String savedState = cookieValue(request, STATE_COOKIE);
            if (error != null || code == null || state == null || savedState == null
                    || !constantTimeEquals(savedState, state)) {
                throw new BusinessException(ErrorCode.INVALID_NAVER_TOKEN);
            }
            token = userService.naverLogin(naverOAuthClient.authenticate(code, state));
        } catch (BusinessException exception) {
            failure = exception.getErrorCode();
        } catch (Exception exception) {
            log.error("네이버 로그인 콜백 처리 중 예외 발생", exception);
            failure = ErrorCode.NAVER_AUTH_UNAVAILABLE;
        }

        ResponseCookie expiredState = ResponseCookie.from(STATE_COOKIE, "")
                .httpOnly(true).secure(isHttps(request)).sameSite("Lax")
                .path("/auth/user/naver").maxAge(Duration.ZERO).build();
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, expiredState.toString())
                .body(popupPage(token, failure));
    }

    private String popupPage(TokenResponse token, ErrorCode error) {
        String targetOrigin = allowedOrigins.split(",")[0].trim();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "haazy:naver-login");
        if (token != null) {
            payload.put("accessToken", token.accessToken());
            payload.put("tokenType", token.tokenType());
            payload.put("expiresIn", token.expiresIn());
        } else {
            payload.put("error", error.getCode());
            payload.put("message", error.getMessage());
        }
        try {
            String json = objectMapper.writeValueAsString(payload).replace("<", "\\u003c");
            String safeOrigin = targetOrigin.replace("\"", "\\\"").replace("<", "\\u003c");
            return "<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\">"
                    + "<meta name=\"viewport\" content=\"width=device-width\"><title>네이버 로그인</title></head>"
                    + "<body><p>로그인 결과를 전달하고 있습니다…</p><script>const result=" + json + ";"
                    + "if(window.opener){window.opener.postMessage(result,\"" + safeOrigin + "\");window.close();}"
                    + "else{document.body.textContent=result.message||'로그인이 완료됐습니다. 이 창을 닫아주세요.';}"
                    + "</script></body></html>";
        } catch (JacksonException exception) {
            return "<!doctype html><html lang=\"ko\"><body>로그인 결과를 처리하지 못했습니다.</body></html>";
        }
    }

    private String randomState() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String cookieValue(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) {
            if (name.equals(cookie.getName())) return cookie.getValue();
        }
        return null;
    }

    private boolean constantTimeEquals(String left, String right) {
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8),
                right.getBytes(StandardCharsets.UTF_8));
    }

    private boolean isHttps(HttpServletRequest request) {
        return request.isSecure()
                || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
    }

    public record NaverConfig(boolean enabled) {
    }
}
