package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class NaverOAuthClientTest {

    @Test
    void authorizationUrlRequiresAccountReauthentication() {
        NaverOAuthClient client = new NaverOAuthClient(
                "client-id",
                "client-secret",
                "http://localhost:8080/auth/user/naver/callback",
                new ObjectMapper());

        String authorizationUrl = client.authorizationUrl("state-value");

        assertThat(authorizationUrl)
                .contains("response_type=code")
                .contains("state=state-value")
                .contains("auth_type=reauthenticate");
    }
}
