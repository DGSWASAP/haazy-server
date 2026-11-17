package com.haazy.org.backend.security;

import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ApiDocumentationSecurityTest {

    private static final List<String> DOCUMENTATION_PATHS = List.of(
            "/swagger-ui.html", "/swagger-ui/index.html", "/swagger-ui/swagger-initializer.js",
            "/v3/api-docs", "/v3/api-docs/haazy", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config");

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired RefreshSessionService sessions;
    @Autowired JdbcTemplate jdbc;

    @Test
    void documentationNeedsAnAdministratorUnlessPublicAccessIsTurnedOn() throws Exception {
        // MockMvc requests come from 127.0.0.1 with Host localhost, like a request through a local proxy.
        mvc.perform(get("/v3/api-docs/haazy")).andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousRequestsCannotReadDocumentationOrSwaggerAssets() throws Exception {
        for (String path : DOCUMENTATION_PATHS) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void regularUsersCannotReadDocumentationOrSwaggerAssets() throws Exception {
        User user = user(UserGrade.BRONZE);
        String authorization = "Bearer " + jwt.createAccessToken(user);
        for (String path : DOCUMENTATION_PATHS) {
            mvc.perform(get(path).header("Authorization", authorization)).andExpect(status().isForbidden());
        }
    }

    @Test
    void administratorsCanReadDocumentationAndSwaggerUi() throws Exception {
        String authorization = adminBearer(users, jwt);
        mvc.perform(get("/v3/api-docs/haazy").header("Authorization", authorization)).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui/index.html").header("Authorization", authorization)).andExpect(status().isOk());
    }

    @Test
    void browserNavigationOpensLoginWithoutExposingApiDocs() throws Exception {
        for (String page : List.of("/swagger-ui.html", "/swagger-ui/index.html")) {
            mvc.perform(get(page).accept(MediaType.TEXT_HTML))
                    .andExpect(status().isFound())
                    .andExpect(redirectedUrl(SwaggerBrowserSession.LOGIN_PATH));
        }
        mvc.perform(get("/account/index.html").param("view", "swagger"))
                .andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/haazy").accept(MediaType.TEXT_HTML))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdministratorBearerTokensCanOpenASwaggerSession() throws Exception {
        mvc.perform(post(SwaggerBrowserSession.SESSION_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(cookie().doesNotExist(SwaggerBrowserSession.COOKIE_NAME));
        mvc.perform(post(SwaggerBrowserSession.SESSION_PATH)
                        .header("Authorization", "Bearer " + jwt.createAccessToken(user(UserGrade.BRONZE))))
                .andExpect(status().isForbidden())
                .andExpect(cookie().doesNotExist(SwaggerBrowserSession.COOKIE_NAME));
    }

    @Test
    void browserSessionOnlyReadsSwaggerAndOutlivesTheRevokedLoginSession() throws Exception {
        User administrator = user(UserGrade.ADMIN);
        var login = sessions.issue(administrator);
        String cookieName = SwaggerBrowserSession.COOKIE_NAME;
        Cookie browserCookie = mvc.perform(post(SwaggerBrowserSession.SESSION_PATH).secure(true)
                        .header("Authorization", "Bearer " + login.accessToken()))
                .andExpect(status().isNoContent())
                .andExpect(cookie().httpOnly(cookieName, true))
                .andExpect(cookie().secure(cookieName, true))
                .andExpect(cookie().path(cookieName, "/"))
                .andExpect(cookie().sameSite(cookieName, "Strict"))
                .andExpect(cookie().maxAge(cookieName, 3600))
                .andReturn().getResponse().getCookie(cookieName);

        for (String path : List.of("/swagger-ui/index.html", "/swagger-ui/swagger-initializer.js",
                "/v3/api-docs/swagger-config", "/v3/api-docs/haazy")) {
            mvc.perform(get(path).cookie(browserCookie)).andExpect(status().isOk());
        }
        mvc.perform(get("/api/users/me").cookie(browserCookie))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + browserCookie.getValue()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(SwaggerBrowserSession.SESSION_PATH).cookie(browserCookie))
                .andExpect(status().isUnauthorized());

        // The login page revokes its login session right after receiving the cookie.
        sessions.revoke(login.refreshToken());
        mvc.perform(get("/v3/api-docs/haazy").cookie(browserCookie))
                .andExpect(status().isOk());

        User admin = users.findById(administrator.getId()).orElseThrow();
        admin.changePassword("changed");
        users.saveAndFlush(admin);
        mvc.perform(get("/v3/api-docs/haazy").cookie(browserCookie))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/swagger-ui/index.html").accept(MediaType.TEXT_HTML).cookie(browserCookie))
                .andExpect(redirectedUrl(SwaggerBrowserSession.LOGIN_PATH));
    }

    @Test
    void plainHttpOnLocalhostGetsACookieThatSafariCanStore() throws Exception {
        String name = SwaggerBrowserSession.LOCAL_HTTP_COOKIE_NAME;
        Cookie local = mvc.perform(post(SwaggerBrowserSession.SESSION_PATH).header("Authorization", adminBearer(users, jwt)))
                .andExpect(status().isNoContent())
                .andExpect(cookie().doesNotExist(SwaggerBrowserSession.COOKIE_NAME))
                .andExpect(cookie().secure(name, false))
                .andExpect(cookie().httpOnly(name, true))
                .andExpect(cookie().sameSite(name, "Strict"))
                .andReturn().getResponse().getCookie(name);
        mvc.perform(get("/v3/api-docs/haazy").cookie(local)).andExpect(status().isOk());
        // The local cookie name is ignored for any other host.
        mvc.perform(get("/v3/api-docs/haazy").cookie(local).with(request -> {
            request.setServerName("api.example.test");
            return request;
        })).andExpect(status().isUnauthorized());
    }

    @Test
    void plainHttpBehindAProxyForAPublicHostKeepsTheSecureCookie() throws Exception {
        mvc.perform(post(SwaggerBrowserSession.SESSION_PATH).header("Authorization", adminBearer(users, jwt))
                        .with(request -> {
                            request.setServerName("api.example.test");
                            return request;
                        }))
                .andExpect(status().isNoContent())
                .andExpect(cookie().secure(SwaggerBrowserSession.COOKIE_NAME, true))
                .andExpect(cookie().doesNotExist(SwaggerBrowserSession.LOCAL_HTTP_COOKIE_NAME));
    }

    @Test
    void anEmptyOrNonBearerAuthorizationHeaderStillUsesTheSwaggerCookie() throws Exception {
        Cookie browserCookie = secureSwaggerCookie(user(UserGrade.ADMIN));
        for (String header : List.of("", "Basic dXNlcjpwYXNz")) {
            mvc.perform(get("/v3/api-docs/haazy").cookie(browserCookie).header("Authorization", header))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/swagger-ui/index.html").accept(MediaType.TEXT_HTML).header("Authorization", ""))
                .andExpect(redirectedUrl(SwaggerBrowserSession.LOGIN_PATH));
    }

    @Test
    void anAdministratorDemotedOutsideTheAppIsSentBackToTheLoginPage() throws Exception {
        User admin = user(UserGrade.ADMIN);
        Cookie browserCookie = secureSwaggerCookie(admin);
        // A direct DB change keeps the security version, so the cookie is still accepted.
        jdbc.update("update users set grade = 'BRONZE' where id = ?", admin.getId());

        mvc.perform(get("/swagger-ui/index.html").accept(MediaType.TEXT_HTML).cookie(browserCookie))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(SwaggerBrowserSession.LOGIN_PATH));
        mvc.perform(get("/v3/api-docs/haazy").cookie(browserCookie))
                .andExpect(status().isForbidden());
    }

    @Test
    void stompTestPageIsNotOnTheRuntimeClasspath() {
        assertThat(new ClassPathResource("static/stomp-test.html").exists()).isFalse();
    }

    private Cookie secureSwaggerCookie(User admin) throws Exception {
        return mvc.perform(post(SwaggerBrowserSession.SESSION_PATH).secure(true)
                        .header("Authorization", "Bearer " + sessions.issue(admin).accessToken()))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie(SwaggerBrowserSession.COOKIE_NAME);
    }

    private User user(UserGrade grade) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@docs.test")
                .password("unused").name("Tester").nickname("Tester").grade(grade).build());
    }
}
