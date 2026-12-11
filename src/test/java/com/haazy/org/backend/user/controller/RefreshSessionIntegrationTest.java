package com.haazy.org.backend.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.AdminUserService;
import com.haazy.org.backend.user.service.RefreshSessionService;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:refresh-integration;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class RefreshSessionIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired RefreshSessionService sessions;
    @Autowired AdminUserService admins;
    @Autowired JwtProvider jwtProvider;
    @Autowired JdbcTemplate jdbc;

    @Test
    void replayRevokesTheRotatedSessionButKeepsOtherDevicesSignedIn() throws Exception {
        User user = createUser();

        String login = login(user);
        String otherAccess = JsonPath.read(login(user), "$.accessToken");
        String first = JsonPath.read(login, "$.refreshToken");

        String refreshed = mvc.perform(tokenRequest("/refresh", first))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String replacement = JsonPath.read(refreshed, "$.refreshToken");
        String access = JsonPath.read(refreshed, "$.accessToken");
        assertThat(replacement).isNotEqualTo(first);

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(user.getId()));
        mvc.perform(tokenRequest("/refresh", first))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mvc.perform(tokenRequest("/refresh", replacement))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + otherAccess))
                .andExpect(status().isOk());
    }

    @Test
    void logoutImmediatelyInvalidatesAccessAndRefreshTokens() throws Exception {
        User user = createUser();
        String login = login(user);
        String access = JsonPath.read(login, "$.accessToken");
        String refresh = JsonPath.read(login, "$.refreshToken");

        mvc.perform(tokenRequest("/logout", refresh)).andExpect(status().isNoContent());
        mvc.perform(tokenRequest("/logout", refresh)).andExpect(status().isNoContent());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mvc.perform(tokenRequest("/refresh", refresh)).andExpect(status().isUnauthorized());
    }

    @Test
    void accessLogoutDeletesOnlyTheCurrentSessionAndItsRefreshToken() throws Exception {
        User user = createUser();
        String login = login(user);
        String access = JsonPath.read(login, "$.accessToken");
        String refresh = JsonPath.read(login, "$.refreshToken");
        String other = login(user);
        String otherAccess = JsonPath.read(other, "$.accessToken");
        String otherRefresh = JsonPath.read(other, "$.refreshToken");

        mvc.perform(post("/auth/user/logout/current")).andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/user/logout/current").header("Authorization", "Bearer " + access))
                .andExpect(status().isNoContent()).andExpect(content().string(""));

        assertThat(jdbc.queryForList("select id from refresh_sessions where user_id = ?", Long.class, user.getId()))
                .containsExactly(sessionId(otherAccess));
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mvc.perform(tokenRequest("/refresh", refresh)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + otherAccess))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(user.getId()));
        mvc.perform(tokenRequest("/refresh", otherRefresh)).andExpect(status().isOk());
    }

    @Test
    void legacyAccessDoesNotSelectASessionToEnd() throws Exception {
        User user = createUser();
        String access = JsonPath.read(login(user), "$.accessToken");
        String legacy = jwtProvider.createAccessToken(user);

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + legacy))
                .andExpect(status().isOk());
        mvc.perform(post("/auth/user/logout/current").header("Authorization", "Bearer " + legacy))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentLoginsRespectTheSessionCapAndRevokeTheOldestSession() throws Exception {
        User user = createUser();
        var oldest = sessions.issue(user);
        mvc.perform(tokenRequest("/refresh", oldest.refreshToken())).andExpect(status().isOk());
        long oldestId = sessionId(oldest.accessToken());

        try (var executor = Executors.newFixedThreadPool(4)) {
            List<Future<?>> logins = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                logins.add(executor.submit(() -> sessions.issue(user)));
            }
            for (var login : logins) {
                login.get(10, TimeUnit.SECONDS);
            }
        }

        assertThat(jdbc.queryForObject("select count(*) from refresh_sessions where user_id = ?",
                Integer.class, user.getId())).isEqualTo(5);
        assertThat(jdbc.queryForObject("select count(*) from consumed_refresh_tokens where session_id = ?",
                Integer.class, oldestId)).isZero();
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + oldest.accessToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cleanupRemovesExpiredAndStaleSessionsAndExpiredReplayRecords() throws Exception {
        User owner = createUser();
        var active = sessions.issue(owner);
        String rotated = mvc.perform(tokenRequest("/refresh", active.refreshToken()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long activeId = sessionId(active.accessToken());
        var expired = sessions.issue(owner);
        long expiredId = sessionId(expired.accessToken());
        var staleUser = createUser();
        long staleId = sessionId(sessions.issue(staleUser).accessToken());
        Timestamp past = Timestamp.from(Instant.now().minusSeconds(60));
        jdbc.update("update consumed_refresh_tokens set expires_at = ? where session_id = ?", past, activeId);
        jdbc.update("update refresh_sessions set expires_at = ? where id = ?", past, expiredId);
        admins.update(staleUser.getEmail(), new UpdateRequest(null, null, UserGrade.ADMIN));

        sessions.purgeExpiredSessions();

        assertThat(jdbc.queryForList("select id from refresh_sessions where id in (?, ?, ?)", Long.class,
                activeId, expiredId, staleId)).containsExactly(activeId);
        assertThat(jdbc.queryForObject("select count(*) from consumed_refresh_tokens where session_id = ?",
                Integer.class, activeId)).isZero();
        mvc.perform(tokenRequest("/refresh", active.refreshToken())).andExpect(status().isUnauthorized());
        mvc.perform(tokenRequest("/refresh", JsonPath.read(rotated, "$.refreshToken")))
                .andExpect(status().isOk());
    }

    @Test
    void roleChangeRejectsTheOldAccessTokenAndDeletesTheStaleSessionOnRefresh() throws Exception {
        User user = createUser();
        var old = sessions.issue(user);
        long id = sessionId(old.accessToken());

        admins.update(user.getEmail(), new UpdateRequest(null, null, UserGrade.ADMIN));

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + old.accessToken()))
                .andExpect(status().isUnauthorized());
        mvc.perform(tokenRequest("/refresh", old.refreshToken())).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from refresh_sessions where id = ?", Integer.class, id))
                .isZero();
    }

    @Test
    void refreshingAnExpiredTokenDeletesItsSessionImmediately() throws Exception {
        var session = sessions.issue(createUser());
        long id = sessionId(session.accessToken());
        jdbc.update("update refresh_sessions set expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), id);

        mvc.perform(tokenRequest("/refresh", session.refreshToken())).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from refresh_sessions where id = ?", Integer.class, id))
                .isZero();
    }

    @Test
    void accessTokenWithStaleEmailIsRejected() throws Exception {
        User user = createUser();
        var session = sessions.issue(user);
        long id = sessionId(session.accessToken());
        jdbc.update("update users set email = ? where id = ?", UUID.randomUUID() + "@example.com", user.getId());

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from refresh_sessions where id = ?", Integer.class, id))
                .isEqualTo(1);
    }

    private long sessionId(String token) {
        return jwtProvider.getPrincipal(jwtProvider.parseClaims(token)).sessionId();
    }

    private User createUser() {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .password(encoder.encode("Current1!")).name("Owner").nickname("Owner")
                .grade(UserGrade.BRONZE).build());
    }

    private String login(User user) throws Exception {
        return mvc.perform(post("/auth/user/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Current1!"}
                                """.formatted(user.getEmail())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private MockHttpServletRequestBuilder tokenRequest(String path, String token) {
        return post("/auth/user" + path).contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(token));
    }
}
