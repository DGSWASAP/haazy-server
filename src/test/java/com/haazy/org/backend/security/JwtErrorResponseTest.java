package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import tools.jackson.databind.json.JsonMapper;

class JwtErrorResponseTest {

    @Test
    void authenticationAndAccessDeniedHandlersEscapeTheRequestPath() throws Exception {
        var mapper = JsonMapper.builder().build();
        String path = "/private/\"quoted\"\\path";
        var request = new MockHttpServletRequest("GET", path);
        var unauthorized = new MockHttpServletResponse();
        var forbidden = new MockHttpServletResponse();

        new JwtAuthenticationEntryPoint(mapper).commence(
                request, unauthorized, new InsufficientAuthenticationException("unauthenticated"));
        new JwtAccessDeniedHandler(mapper).handle(request, forbidden, new AccessDeniedException("forbidden"));

        assertThat(unauthorized.getStatus()).isEqualTo(401);
        assertThat(forbidden.getStatus()).isEqualTo(403);
        var unauthorizedBody = mapper.readTree(unauthorized.getContentAsString());
        var forbiddenBody = mapper.readTree(forbidden.getContentAsString());
        assertThat(unauthorizedBody.get("code").asString()).isEqualTo("UNAUTHORIZED");
        assertThat(forbiddenBody.get("code").asString()).isEqualTo("FORBIDDEN");
        assertThat(unauthorizedBody.get("path").asString()).isEqualTo(path);
        assertThat(forbiddenBody.get("path").asString()).isEqualTo(path);
    }
}
