package com.haazy.org.backend.security;

import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import io.swagger.v3.oas.annotations.Hidden;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@Hidden
@RestController
public class DocumentationAccess {

    static final String COOKIE = "haazy-docs";
    public static final RequestMatcher DOCUMENTS = new OrRequestMatcher(
            pathPattern("/swagger-ui.html"), pathPattern("/swagger-ui/**"),
            pathPattern("/v3/api-docs/**"), pathPattern("/v3/api-docs.yaml/**"),
            pathPattern("/webjars/swagger-ui/**"));

    // Only the authenticated administrator's Bearer header can authorize this POST.
    @PostMapping("/auth/admin/swagger")
    public ResponseEntity<Void> open(@RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        String token = JwtAuthenticationFilter.bearerToken(authorization);
        HttpHeaders headers = new HttpHeaders();
        for (String path : List.of("/swagger-ui", "/swagger-ui.html", "/v3/api-docs", "/v3/api-docs.yaml")) {
            headers.add(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, token)
                    .path(path).httpOnly(true).secure(true).sameSite("Strict").maxAge(600).build().toString());
        }
        return ResponseEntity.noContent().headers(headers).build();
    }
}
