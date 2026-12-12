package com.haazy.org.backend.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {
        "app.mail.from=fixture@example.invalid",
        "spring.datasource.url=${RESET_TEST_URL:jdbc:h2:mem:reset-contract;MODE=MariaDB;DB_CLOSE_DELAY=-1}",
        "spring.datasource.username=${RESET_TEST_USER:sa}", "spring.datasource.password=${RESET_TEST_PASSWORD:}",
        "spring.datasource.driver-class-name=${RESET_TEST_DRIVER:org.h2.Driver}",
        "spring.jpa.properties.hibernate.dialect=${RESET_TEST_DIALECT:org.hibernate.dialect.H2Dialect}"
})
@AutoConfigureMockMvc
class PasswordResetIntegrationTest {
    private static final String ROOT = "/auth/user/password-reset";
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JavaMailSender mail;
    private final BlockingQueue<SimpleMailMessage> deliveries = new LinkedBlockingQueue<>();

    @BeforeEach
    void captureMail() {
        doAnswer(call -> {
            deliveries.add(call.getArgument(0, SimpleMailMessage.class));
            return null;
        }).when(mail).send(any(SimpleMailMessage.class));
    }

    @Test
    void twoConcurrentConfirmationsChangePasswordOnceAndRevokeBothSessionTokens() throws Exception {
        var owner = account();
        String email = owner.getEmail();
        String session = login(email, "Before123!").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String code = issued(email);
        assertThat(new PasswordResetController.ConfirmRequest(email, code, "After123!").toString())
                .doesNotContain(email, code, "After123!");
        assertThat(jdbc.queryForObject("select code_hash from password_reset_codes where user_id=?", String.class, owner.getId()))
                .hasSize(64).doesNotContain(code);
        var start = new CountDownLatch(1);
        Callable<Integer> submission = () -> {
            start.await();
            return confirm(email, code).andReturn().getResponse().getStatus();
        };
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(submission);
            var second = workers.submit(submission);
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 400);
        }
        confirm(email, code).andExpect(status().isBadRequest());
        String access = JsonPath.read(session, "$.accessToken");
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access)).andExpect(status().isUnauthorized());
        String refresh = JsonPath.read(session, "$.refreshToken");
        postJson("/auth/user/refresh", "{\"refreshToken\":\"" + refresh + "\"}").andExpect(status().isUnauthorized());
        login(email, "Before123!").andExpect(status().isUnauthorized());
        login(email, "After123!").andExpect(status().isOk());
    }

    @Test
    void unknownAddressAndCooldownHaveTheSameEmptyAcceptedResponse() throws Exception {
        send(UUID.randomUUID() + "@dgsw.hs.kr");
        var owner = account();
        issued(" " + owner.getEmail().toUpperCase(java.util.Locale.ROOT) + " ");
        send(owner.getEmail());
        assertThat(deliveries.poll(300, TimeUnit.MILLISECONDS)).isNull();
        for (int i = 0; i < 3; i++) send(owner.getEmail());
        postJson(ROOT + "/send", "{\"email\":\"" + owner.getEmail() + "\"}").andExpect(status().isTooManyRequests());
        postJson(ROOT + "/send", "{\"email\":\"fixture@example.invalid\"}").andExpect(status().isBadRequest());
    }

    @Test
    void reissueInvalidatesEarlierCodeAndFailedAttemptsCommit() throws Exception {
        var owner = account();
        String email = owner.getEmail();
        String first = issued(email);
        jdbc.update("update security_rate_limits set expires_at=current_timestamp where tokens=0");
        String second = issued(email);
        assertThat(second).isNotEqualTo(first);
        for (int i = 0; i < 5; i++) confirm(email, first).andExpect(status().isBadRequest());
        confirm(email, second).andExpect(status().isBadRequest());
        login(email, "Before123!").andExpect(status().isOk());
    }

    @Test
    void expiryAndSignupPurposeAreEnforced() throws Exception {
        var owner = account();
        String email = owner.getEmail();
        String code = issued(email);
        postJson("/auth/user/email-verification/confirm", "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}")
                .andExpect(status().isBadRequest());
        confirm(email, "123456").andExpect(status().isBadRequest());
        confirm(email, "A".repeat(43)).andExpect(status().isBadRequest());
        jdbc.update("update password_reset_codes set expires_at=current_timestamp where user_id=?", owner.getId());
        confirm(email, code).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PASSWORD_RESET_CODE"));
        login(email, "Before123!").andExpect(status().isOk());
    }

    @Test
    void ordinaryPasswordChangeInvalidatesPendingCodeAndOtherAccountsCannotUseIt() throws Exception {
        var owner = account();
        var other = account();
        String code = issued(owner.getEmail());
        confirm(other.getEmail(), code).andExpect(status().isBadRequest());
        String session = login(owner.getEmail(), "Before123!").andReturn().getResponse().getContentAsString();
        String access = JsonPath.read(session, "$.accessToken");
        mvc.perform(patch("/api/users/me/password").header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"currentPassword":"Before123!","newPassword":"Changed123!"}
                    """)).andExpect(status().isNoContent());
        confirm(owner.getEmail(), code).andExpect(status().isBadRequest());
        login(owner.getEmail(), "Changed123!").andExpect(status().isOk());
        login(other.getEmail(), "Before123!").andExpect(status().isOk());
    }

    @Test
    void slowMailDeliveryDoesNotDelayTheAcceptedResponse() throws Exception {
        var owner = account();
        var delivering = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            delivering.countDown();
            release.await(10, TimeUnit.SECONDS);
            return null;
        }).when(mail).send(any(SimpleMailMessage.class));
        try (var requester = Executors.newSingleThreadExecutor()) {
            var response = requester.submit(() -> {
                send(owner.getEmail());
                return true;
            });
            try {
                assertThat(delivering.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(response.get(2, TimeUnit.SECONDS)).isTrue();
                send(UUID.randomUUID() + "@dgsw.hs.kr");
            } finally {
                release.countDown();
            }
        }
    }

    private User account() {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@dgsw.hs.kr").name("Fixture")
                .nickname("Fixture").password(encoder.encode("Before123!")).grade(UserGrade.BRONZE).build());
    }

    private String issued(String email) throws Exception {
        send(email);
        var message = deliveries.poll(5, TimeUnit.SECONDS);
        assertThat(message).isNotNull();
        assertThat(message.getTo()).containsExactly(email.trim().toLowerCase(java.util.Locale.ROOT));
        var matcher = Pattern.compile("\\b[0-9a-f]{32}\\b").matcher(message.getText());
        assertThat(matcher.find()).isTrue();
        return matcher.group();
    }

    private void send(String email) throws Exception {
        postJson(ROOT + "/send", "{\"email\":\"" + email + "\"}").andExpect(status().isAccepted())
                .andExpect(content().string("")).andExpect(header().string("Cache-Control", "no-store"));
    }

    private ResultActions login(String email, String password) throws Exception {
        return postJson("/auth/user/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private ResultActions confirm(String email, String code) throws Exception {
        return postJson(ROOT + "/confirm", "{\"email\":\"" + email + "\",\"code\":\"" + code + "\",\"newPassword\":\"After123!\"}");
    }

    private ResultActions postJson(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
