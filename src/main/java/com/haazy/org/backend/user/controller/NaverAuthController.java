package com.haazy.org.backend.user.controller;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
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
@Tag(name = "네이버 웹 로그인", description = "팝업 기반 네이버 OAuth 로그인 흐름. 브라우저가 시작 및 콜백 URL을 사용합니다.")
@SecurityRequirements
public class NaverAuthController {

    private static final String STATE_COOKIE = "HAAZY_NAVER_STATE";
    private static final String ORIGIN_COOKIE = "HAAZY_NAVER_ORIGIN";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final NaverOAuthClient naverOAuthClient;
    private final UserService userService;
    private final ObjectMapper objectMapper;

    @Value("${cors.allowed-origins:http://localhost:3000}")
    private String allowedOrigins;

    @GetMapping("/config")
    @Operation(summary = "네이버 웹 로그인 설정 확인", description = "**필수 값:** 없음.\n\n네이버 OAuth 연동 설정 여부를 반환합니다. enabled가 false이면 웹 로그인 시작 요청을 사용할 수 없습니다.")
    @ApiResponse(responseCode = "200", description = "설정 여부 반환")
    public ResponseEntity<NaverConfig> config() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new NaverConfig(naverOAuthClient.isConfigured()));
    }

    @GetMapping("/start")
    @Operation(summary = "네이버 웹 로그인 시작", description = "**필수 값:** 없음.\n\n5분 유효한 상태 확인 쿠키를 설정하고 네이버 인증 화면으로 리다이렉트합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "302", description = "네이버 인증 화면으로 이동. Location 및 Set-Cookie 헤더 반환"),
            @ApiResponse(responseCode = "503", description = "네이버 인증 설정 또는 서비스를 사용할 수 없음")
    })
    public ResponseEntity<Void> start(HttpServletRequest request) {
        String state = randomState();
        ResponseCookie stateCookie = ResponseCookie.from(STATE_COOKIE, state)
                .httpOnly(true).secure(isHttps(request)).sameSite("Lax")
                .path("/auth/user/naver").maxAge(Duration.ofMinutes(5)).build();
        ResponseCookie originCookie = ResponseCookie.from(
                        ORIGIN_COOKIE, encodeOrigin(resolveOpenerOrigin(request)))
                .httpOnly(true).secure(isHttps(request)).sameSite("Lax")
                .path("/auth/user/naver").maxAge(Duration.ofMinutes(5)).build();
        return ResponseEntity.status(302)
                .location(URI.create(naverOAuthClient.authorizationUrl(state)))
                .header(HttpHeaders.SET_COOKIE, stateCookie.toString(), originCookie.toString())
                .cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping(value = "/callback", produces = MediaType.TEXT_HTML_VALUE)
    @Operation(summary = "네이버 웹 로그인 콜백", description = "**필수 값:** 성공 콜백에서는 `code`, `state` 쿼리 값과 로그인 시작 시 설정된 상태 쿠키가 필요합니다. 실패 콜백에서는 네이버가 `error`를 전달할 수 있습니다.\n\n네이버가 브라우저를 통해 호출하며, 서버는 상태값을 검사한 뒤 결과를 팝업 HTML로 반환합니다. 클라이언트가 직접 호출하는 로그인 API가 아닙니다.")
    @ApiResponse(responseCode = "200", description = "로그인 결과를 부모 창에 전달하는 HTML. 인증 실패도 HTML 안의 오류 메시지로 전달됩니다.")
    public ResponseEntity<String> callback(
            @Parameter(name = "code", in = ParameterIn.QUERY, required = false,
                    description = "네이버가 로그인 성공 시 발급하는 인가 코드. 성공 콜백에서 필요합니다.")
            @RequestParam(required = false) String code,
            @Parameter(name = "state", in = ParameterIn.QUERY, required = false,
                    description = "로그인 시작 시 생성한 상태값. 성공 콜백에서 필요하며 쿠키와 일치해야 합니다.")
            @RequestParam(required = false) String state,
            @Parameter(name = "error", in = ParameterIn.QUERY, required = false,
                    description = "네이버가 로그인 실패 시 전달하는 오류 코드")
            @RequestParam(required = false) String error,
            HttpServletRequest request
    ) {
        ErrorCode failure = null;
        TokenResponse token = null;
        String targetOrigin = resolveCallbackOrigin(request);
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

        ResponseCookie expiredState = expiredCookie(STATE_COOKIE, request);
        ResponseCookie expiredOrigin = expiredCookie(ORIGIN_COOKIE, request);
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, expiredState.toString(), expiredOrigin.toString())
                .body(popupPage(token, failure, targetOrigin));
    }

    private ResponseCookie expiredCookie(String name, HttpServletRequest request) {
        return ResponseCookie.from(name, "")
                .httpOnly(true).secure(isHttps(request)).sameSite("Lax")
                .path("/auth/user/naver").maxAge(Duration.ZERO).build();
    }

    private String popupPage(TokenResponse token, ErrorCode error, String targetOrigin) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "haazy:naver-login");
        if (token != null) {
            payload.put("accessToken", token.accessToken());
            payload.put("refreshToken", token.refreshToken());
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

    private String resolveOpenerOrigin(HttpServletRequest request) {
        String requestOrigin = requestOrigin(request);
        String refererOrigin = normalizeOrigin(request.getHeader(HttpHeaders.REFERER));
        if (refererOrigin != null
                && (refererOrigin.equals(requestOrigin) || configuredOrigins().contains(refererOrigin))) {
            return refererOrigin;
        }
        return requestOrigin;
    }

    private String resolveCallbackOrigin(HttpServletRequest request) {
        String requestOrigin = requestOrigin(request);
        String encodedOrigin = cookieValue(request, ORIGIN_COOKIE);
        if (encodedOrigin == null) return requestOrigin;
        try {
            String savedOrigin = new String(Base64.getUrlDecoder().decode(encodedOrigin),
                    StandardCharsets.UTF_8);
            String normalizedOrigin = normalizeOrigin(savedOrigin);
            if (normalizedOrigin != null
                    && (normalizedOrigin.equals(requestOrigin)
                    || configuredOrigins().contains(normalizedOrigin))) {
                return normalizedOrigin;
            }
        } catch (IllegalArgumentException ignored) {
            // 변조되거나 손상된 쿠키는 현재 요청 origin으로 안전하게 대체한다.
        }
        return requestOrigin;
    }

    private String encodeOrigin(String origin) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(origin.getBytes(StandardCharsets.UTF_8));
    }

    private List<String> configuredOrigins() {
        return java.util.Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .map(this::normalizeOrigin)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private String requestOrigin(HttpServletRequest request) {
        String forwardedProto = firstHeaderValue(request.getHeader("X-Forwarded-Proto"));
        String scheme = forwardedProto == null ? request.getScheme() : forwardedProto;
        String forwardedHost = firstHeaderValue(request.getHeader("X-Forwarded-Host"));
        String host = forwardedHost == null ? request.getHeader(HttpHeaders.HOST) : forwardedHost;
        if (host == null || host.isBlank()) {
            host = request.getServerName();
            int port = request.getServerPort();
            if (!("http".equalsIgnoreCase(scheme) && port == 80)
                    && !("https".equalsIgnoreCase(scheme) && port == 443)) {
                host += ":" + port;
            }
        }
        String origin = normalizeOrigin(scheme + "://" + host);
        if (origin == null) {
            throw new IllegalArgumentException("Invalid request origin");
        }
        return origin;
    }

    private String firstHeaderValue(String value) {
        if (value == null || value.isBlank()) return null;
        return value.split(",", 2)[0].trim();
    }

    private String normalizeOrigin(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            if (scheme == null || uri.getHost() == null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                return null;
            }
            int port = uri.getPort();
            if (("http".equalsIgnoreCase(scheme) && port == 80)
                    || ("https".equalsIgnoreCase(scheme) && port == 443)) {
                port = -1;
            }
            return new URI(scheme.toLowerCase(), null, uri.getHost().toLowerCase(), port,
                    null, null, null).toString();
        } catch (IllegalArgumentException | URISyntaxException exception) {
            return null;
        }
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
                || "https".equalsIgnoreCase(
                        firstHeaderValue(request.getHeader("X-Forwarded-Proto")));
    }

    public record NaverConfig(
            @Schema(description = "네이버 OAuth 설정 완료 여부") boolean enabled
    ) {
    }
}
