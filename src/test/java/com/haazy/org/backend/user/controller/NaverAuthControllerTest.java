package com.haazy.org.backend.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.service.UserService;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class NaverAuthControllerTest {

    private NaverOAuthClient naverOAuthClient;
    private UserService userService;
    private NaverAuthController controller;

    @BeforeEach
    void setUp() {
        naverOAuthClient = mock(NaverOAuthClient.class);
        userService = mock(UserService.class);
        controller = new NaverAuthController(naverOAuthClient, userService, new ObjectMapper());
        ReflectionTestUtils.setField(controller, "allowedOrigins",
                "http://localhost:3000,http://localhost:5173");
    }

    @Test
    void callbackPostsLoginResultToTheOriginThatOpenedThePopup() {
        when(naverOAuthClient.authorizationUrl(anyString()))
                .thenAnswer(invocation -> "https://nid.naver.com/oauth2.0/authorize?state="
                        + invocation.getArgument(0, String.class));
        MockHttpServletRequest startRequest = request();
        startRequest.addHeader(HttpHeaders.REFERER, "http://localhost:8080/account/index.html");

        var startResponse = controller.start(startRequest);
        List<String> cookies = startResponse.getHeaders().get(HttpHeaders.SET_COOKIE);
        String state = cookieValue(cookies, "HAAZY_NAVER_STATE");
        String origin = cookieValue(cookies, "HAAZY_NAVER_ORIGIN");

        var identity = new NaverOAuthClient.VerifiedIdentity("naver-sub", "person@naver.com");
        when(naverOAuthClient.authenticate("code", state)).thenReturn(identity);
        when(userService.naverLogin(identity)).thenReturn(
                new TokenResponse("service-token", "Bearer", 3600, "refresh-token"));
        MockHttpServletRequest callbackRequest = request();
        callbackRequest.setCookies(
                new Cookie("HAAZY_NAVER_STATE", state),
                new Cookie("HAAZY_NAVER_ORIGIN", origin));

        var callbackResponse = controller.callback("code", state, null, callbackRequest);

        assertThat(callbackResponse.getBody())
                .contains("service-token")
                .contains("postMessage(result,\"http://localhost:8080\")");
        assertThat(callbackResponse.getHeaders().get(HttpHeaders.SET_COOKIE)).hasSize(2);
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(8080);
        request.addHeader(HttpHeaders.HOST, "localhost:8080");
        return request;
    }

    private String cookieValue(List<String> cookies, String name) {
        return cookies.stream()
                .filter(cookie -> cookie.startsWith(name + "="))
                .map(cookie -> cookie.substring(name.length() + 1, cookie.indexOf(';')))
                .findFirst()
                .orElseThrow();
    }
}
