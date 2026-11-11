package com.haazy.org.backend.user.controller;

import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:profile-integration;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class UserProfileIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PointTransactionRepository points;
    @Autowired JwtProvider jwt;
    @Autowired PasswordEncoder encoder;
    @Autowired RefreshSessionService sessions;
    @Autowired JdbcTemplate jdbc;
    User owner;
    User other;
    String token;

    @BeforeEach
    void seed() {
        owner = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .password(encoder.encode("Current1!")).name("Owner").nickname("Original")
                .googleSubject(UUID.randomUUID().toString())
                .grade(UserGrade.BRONZE).build());
        other = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .password(encoder.encode("OtherPass1!")).name("Other").nickname("Other")
                .grade(UserGrade.GOLD).build());
        token = "Bearer " + jwt.createAccessToken(owner);
    }

    MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, String json) {
        return request.header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @Test
    void getReturnsOnlyAuthenticatedUsersPublicFields() throws Exception {
        mvc.perform(get("/api/users/me").header("Authorization", token).param("id", other.getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(owner.getId()))
                .andExpect(jsonPath("$.email").value(owner.getEmail()))
                .andExpect(jsonPath("$.grade").value("BRONZE"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.pointBalance").value(0))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.googleSubject").doesNotExist());
    }

    @Test
    void profileReturnsOnlyOwnersNetPointsAndReflectsNewTransactions() throws Exception {
        points.saveAllAndFlush(List.of(
                new PointTransaction(owner, 5000, "포인트 충전", LocalDateTime.now()),
                new PointTransaction(owner, 2000, "심부름 보상", LocalDateTime.now()),
                new PointTransaction(owner, -1200, "포인트 사용", LocalDateTime.now()),
                new PointTransaction(other, 900000, "다른 회원의 포인트", LocalDateTime.now())
        ));

        mvc.perform(get("/api/users/me").header("Authorization", token).param("id", other.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(owner.getId()))
                .andExpect(jsonPath("$.pointBalance").value(5800));

        points.saveAndFlush(new PointTransaction(owner, -1000, "추가 포인트 사용", LocalDateTime.now()));
        mvc.perform(get("/api/users/me").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pointBalance").value(4800));
    }

    @Test
    void profileSupportsPointBalancesBeyondIntegerRange() throws Exception {
        points.saveAndFlush(new PointTransaction(owner, 3_000_000_000L, "포인트 적립", LocalDateTime.now()));

        mvc.perform(get("/api/users/me").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pointBalance").value(3_000_000_000L));
    }

    @Test
    void allProfileEndpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/users/me").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nickname\":\"Changed\"}")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/users/me/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"Current1!\",\"newPassword\":\"NextPass2!\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void malformedTokenIsRejected() throws Exception {
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void deletedUsersTokenIsRejected() throws Exception {
        users.deleteById(owner.getId());
        mvc.perform(get("/api/users/me").header("Authorization", token)).andExpect(status().isUnauthorized());
    }

    @Test
    void nicknameOnlyUpdatePersistsAndKeepsOtherFields() throws Exception {
        points.saveAllAndFlush(List.of(
                new PointTransaction(owner, 5000, "포인트 충전", LocalDateTime.now()),
                new PointTransaction(owner, -1200, "포인트 사용", LocalDateTime.now())
        ));
        mvc.perform(body(patch("/api/users/me"), "{\"nickname\":\" Changed \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("Changed"))
                .andExpect(jsonPath("$.name").value("Owner"))
                .andExpect(jsonPath("$.pointBalance").value(3800));
        assertThat(points.balance(owner.getId())).isEqualTo(3800);
        User saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getNickname()).isEqualTo("Changed");
        assertThat(saved.getPassword()).isEqualTo(owner.getPassword());
        assertThat(saved.getEmail()).isEqualTo(owner.getEmail());
        assertThat(saved.getGrade()).isEqualTo(UserGrade.BRONZE);
        assertThat(users.findById(other.getId()).orElseThrow().getNickname()).isEqualTo("Other");
    }

    @Test
    void bothProfileFieldsCanBeUpdated() throws Exception {
        mvc.perform(body(patch("/api/users/me"), "{\"name\":\" New name \",\"nickname\":\"New nickname\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("New name"))
                .andExpect(jsonPath("$.nickname").value("New nickname"));
    }

    @Test
    void suppliedUserIdGradeEmailAndPasswordCannotModifyProtectedFields() throws Exception {
        mvc.perform(body(patch("/api/users/me"), "{\"id\":" + other.getId()
                + ",\"email\":\"attacker@example.com\",\"grade\":\"ADMIN\",\"password\":\"Injected1!\",\"pointBalance\":999999,\"nickname\":\"Changed\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(owner.getId()))
                .andExpect(jsonPath("$.grade").value("BRONZE"))
                .andExpect(jsonPath("$.pointBalance").value(0));
        assertThat(points.balance(owner.getId())).isZero();
        User saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getEmail()).isEqualTo(owner.getEmail());
        assertThat(saved.getPassword()).isEqualTo(owner.getPassword());
        assertThat(users.findById(other.getId()).orElseThrow().getNickname()).isEqualTo("Other");
    }

    @Test
    void emptyAndNullOnlyUpdatesReturn400() throws Exception {
        for (String json : new String[]{"{}", "{\"name\":null,\"nickname\":null}"}) {
            mvc.perform(body(patch("/api/users/me"), json)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void blankAndOversizedProfileFieldsReturn400WithoutSaving() throws Exception {
        for (String json : new String[]{"{\"nickname\":\" \"}", "{\"name\":\"\"}",
                "{\"name\":\"" + "x".repeat(31) + "\"}"}) {
            mvc.perform(body(patch("/api/users/me"), json)).andExpect(status().isBadRequest());
        }
        assertThat(users.findById(owner.getId()).orElseThrow().getName()).isEqualTo("Owner");
    }

    @Test
    void invalidJsonReturns400() throws Exception {
        mvc.perform(body(patch("/api/users/me"), "{")).andExpect(status().isBadRequest());
    }

    @Test
    void correctCurrentPasswordChangesHashAndLoginCredentials() throws Exception {
        mvc.perform(body(patch("/api/users/me/password"),
                        "{\"currentPassword\":\"Current1!\",\"newPassword\":\"NextPass2!\"}"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        User saved = users.findById(owner.getId()).orElseThrow();
        assertThat(saved.getPassword()).isNotEqualTo("NextPass2!").isNotEqualTo(owner.getPassword());
        assertThat(encoder.matches("NextPass2!", saved.getPassword())).isTrue();
        assertThat(users.findById(other.getId()).orElseThrow().getPassword()).isEqualTo(other.getPassword());
        mvc.perform(post("/auth/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + owner.getEmail() + "\",\"password\":\"Current1!\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + owner.getEmail() + "\",\"password\":\"NextPass2!\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").exists());
    }

    @Test
    void wrongCurrentPasswordCannotChangeHashOrRevokeSessions() throws Exception {
        sessions.issue(owner);
        mvc.perform(body(patch("/api/users/me/password"),
                        "{\"currentPassword\":\"WrongPass1!\",\"newPassword\":\"NextPass2!\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));
        assertThat(users.findById(owner.getId()).orElseThrow().getPassword()).isEqualTo(owner.getPassword());
        assertThat(countSessions(owner)).isEqualTo(1);
    }

    @Test
    void missingPasswordFieldsAndWeakPasswordsAreRejected() throws Exception {
        for (String json : new String[]{"{}", "{\"newPassword\":\"NextPass2!\"}",
                "{\"currentPassword\":\"Current1!\"}",
                "{\"currentPassword\":\"Current1!\",\"newPassword\":\"password123\"}",
                "{\"currentPassword\":\"Current1!\",\"newPassword\":\"Ab1!\"}"}) {
            mvc.perform(body(patch("/api/users/me/password"), json)).andExpect(status().isBadRequest());
        }
        assertThat(users.findById(owner.getId()).orElseThrow().getPassword()).isEqualTo(owner.getPassword());
    }

    @Test
    void utf8PasswordsBeyondBcryptByteLimitAreRejected() throws Exception {
        mvc.perform(body(patch("/api/users/me/password"),
                "{\"currentPassword\":\"Current1!\",\"newPassword\":\"" + "가".repeat(24) + "A1!\"}"))
                .andExpect(status().isBadRequest());
        assertThat(users.findById(owner.getId()).orElseThrow().getPassword()).isEqualTo(owner.getPassword());
    }

    @Test
    void passwordAtBcryptByteLimitWorks() throws Exception {
        String password = "a".repeat(69) + "A1!";
        mvc.perform(body(patch("/api/users/me/password"),
                "{\"currentPassword\":\"Current1!\",\"newPassword\":\"" + password + "\"}"))
                .andExpect(status().isNoContent());
        assertThat(encoder.matches(password, users.findById(owner.getId()).orElseThrow().getPassword())).isTrue();
    }

    @Test
    void passwordChangeDeletesAllOwnSessionsAndReplayRecordsBeforeAnyRefreshRequest() throws Exception {
        var first = sessions.issue(owner);
        var second = sessions.issue(owner);
        var otherSession = sessions.issue(other);
        var rotated = sessions.refresh(first.refreshToken());
        long rotatedId = jwt.getPrincipal(jwt.parseClaims(rotated.accessToken())).sessionId();
        assertThat(countSessions(owner)).isEqualTo(2);
        assertThat(countReplayRecords(rotatedId)).isEqualTo(1);

        mvc.perform(patch("/api/users/me/password")
                        .header("Authorization", "Bearer " + rotated.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"Current1!","newPassword":"NextPass2!"}
                                """))
                .andExpect(status().isNoContent());

        assertThat(countSessions(owner)).isZero();
        assertThat(countReplayRecords(rotatedId)).isZero();
        assertThat(countSessions(other)).isEqualTo(1);
        for (String access : List.of(rotated.accessToken(), second.accessToken())) {
            mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                    .andExpect(status().isUnauthorized());
        }
        for (String refresh : List.of(first.refreshToken(), rotated.refreshToken(), second.refreshToken())) {
            mvc.perform(post("/auth/user/refresh").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + refresh + "\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        }
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + otherSession.accessToken()))
                .andExpect(status().isOk());
    }

    private int countSessions(User user) {
        return jdbc.queryForObject("select count(*) from refresh_sessions where user_id = ?",
                Integer.class, user.getId());
    }

    private int countReplayRecords(long sessionId) {
        return jdbc.queryForObject("select count(*) from consumed_refresh_tokens where session_id = ?",
                Integer.class, sessionId);
    }

    @Test
    void concurrentChangesRequireTheLatestCurrentPassword() throws Exception {
        var ready = new java.util.concurrent.CountDownLatch(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> changeConcurrently("FirstPass2!", ready, start));
            var second = executor.submit(() -> changeConcurrently("SecondPass3!", ready, start));
            assertThat(ready.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            start.countDown();
            int firstStatus = first.get(10, java.util.concurrent.TimeUnit.SECONDS);
            int secondStatus = second.get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(java.util.List.of(firstStatus, secondStatus)).contains(204);
            assertThat(firstStatus == 204 ? secondStatus : firstStatus).isIn(400, 401);
            String hash = users.findById(owner.getId()).orElseThrow().getPassword();
            assertThat(encoder.matches("FirstPass2!", hash) ^ encoder.matches("SecondPass3!", hash)).isTrue();
        }
    }

    private int changeConcurrently(String newPassword, java.util.concurrent.CountDownLatch ready,
                                   java.util.concurrent.CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent test did not start");
        }
        return mvc.perform(body(patch("/api/users/me/password"),
                        "{\"currentPassword\":\"Current1!\",\"newPassword\":\"" + newPassword + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void swaggerGroupsProfileAndHistoryEndpointsUnderMyPage() throws Exception {
        mvc.perform(get("/v3/api-docs/haazy").header("Authorization", adminBearer(users, jwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/users/me'].get.tags").value(contains("마이페이지")))
                .andExpect(jsonPath("$.paths['/api/users/me'].patch.tags").value(contains("마이페이지")))
                .andExpect(jsonPath("$.paths['/api/users/me/password'].patch.tags").value(contains("마이페이지")))
                .andExpect(jsonPath("$.paths['/api/errands/me'].get.tags").value(contains("마이페이지")))
                .andExpect(jsonPath("$.paths['/api/errands/me/history'].get.tags").value(contains("마이페이지")))
                .andExpect(jsonPath("$.paths['/api/points/me/transactions'].get.tags").value(contains("마이페이지")))
                .andExpect(jsonPath("$.paths['/api/errands'].get.tags").value(contains("대신해드림")));
    }
}
