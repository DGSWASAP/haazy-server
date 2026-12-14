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
import org.springframework.mock.web.MockHttpServletResponse;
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
        assertThat(race(() -> confirm(email, code))).extracting(MockHttpServletResponse::getStatus)
                .containsExactlyInAnyOrder(204, 400);
        confirm(email, code).andExpect(status().isBadRequest());
        assertPasswordChanged(email, session);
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
        releaseCooldown();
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

    @Test
    void otpAndTokenAreEachConsumedOnceAndExistingSessionsEndOnlyAfterCompletion() throws Exception {
        var owner = account();
        String email = owner.getEmail();
        String session = login(email, "Before123!").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String code = issuedOtp(email);
        assertThat(stored(owner)).startsWith("pin1:").hasSize(48);
        var verified = race(() -> verify(email, code));
        assertThat(verified).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 400);
        var success = verified.stream().filter(r -> r.getStatus() == 200).findFirst().orElseThrow();
        String token = JsonPath.read(success.getContentAsString(), "$.resetToken");
        assertThat(stored(owner)).startsWith("token1:").hasSize(50).doesNotContain(token);
        reject(verify(email, code));
        login(email, "Before123!").andExpect(status().isOk());
        complete(email, token, "weak").andExpect(status().isBadRequest());
        complete(email, token, "Ab1!" + "가".repeat(23)).andExpect(status().isBadRequest());
        var completed = race(() -> complete(email, token));
        assertThat(completed).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(204, 400);
        var changed = completed.stream().filter(r -> r.getStatus() == 204).findFirst().orElseThrow();
        assertThat(changed.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(changed.getContentAsString()).isEmpty();
        reject(complete(email, token));
        assertThat(jdbc.queryForObject("select count(*) from password_reset_codes where user_id=?", Integer.class,
                owner.getId())).isZero();
        assertPasswordChanged(email, session);
    }

    @Test
    void otpSendHidesMembershipSharesLegacyCooldownAndLimitsFailures() throws Exception {
        String unknown = UUID.randomUUID() + "@dgsw.hs.kr";
        sendOtp(unknown);
        reject(verify(unknown, "012345"));
        String email = account().getEmail();
        String pin = issuedOtp(" " + email.toUpperCase(java.util.Locale.ROOT) + " ");
        send(email);
        sendOtp(email);
        assertThat(deliveries.poll(300, TimeUnit.MILLISECONDS)).isNull();
        String wrong = pin.equals("012345") ? "123456" : "012345";
        for (int i = 0; i < 5; i++) reject(verify(email, wrong));
        reject(verify(email, pin));
        login(email, "Before123!").andExpect(status().isOk());
    }

    @Test
    void otpAndTokenRejectExpiredOrSupersededChallengesAndDifferentAccounts() throws Exception {
        var owner = account();
        String email = owner.getEmail();
        String first = issuedOtp(email);
        releaseCooldown();
        String pin = issuedOtp(email);
        assertThat(pin).isNotEqualTo(first);
        reject(verify(email, first));
        jdbc.update("update password_reset_codes set expires_at=current_timestamp where user_id=?", owner.getId());
        reject(verify(email, pin));
        releaseCooldown();
        String token = verifiedToken(email, issuedOtp(email));
        reject(complete(account().getEmail(), token));
        jdbc.update("update password_reset_codes set expires_at=current_timestamp where user_id=?", owner.getId());
        reject(complete(email, token));
        releaseCooldown();
        String current = verifiedToken(email, issuedOtp(email));
        releaseCooldown();
        String nextPin = issuedOtp(email);
        reject(complete(email, current));
        String next = verifiedToken(email, nextPin);
        jdbc.update("update users set security_version=security_version+1 where id=?", owner.getId());
        reject(complete(email, next));
        login(email, "Before123!").andExpect(status().isOk());
    }

    @Test
    void signupLegacyAndOtpProofsCannotBeInterchanged() throws Exception {
        String email = account().getEmail();
        String legacy = issued(email);
        verify(email, legacy).andExpect(status().isBadRequest());
        reject(verify(email, "012345"));
        releaseCooldown();
        String pin = issuedOtp(email);
        reject(confirm(email, legacy));
        confirm(email, pin).andExpect(status().isBadRequest());
        complete(email, pin).andExpect(status().isBadRequest());
        postJson("/auth/user/email-verification/confirm", "{\"email\":\"" + email + "\",\"code\":\"" + pin + "\"}")
                .andExpect(status().isBadRequest());
        String token = verifiedToken(email, pin);
        confirm(email, token).andExpect(status().isBadRequest());
        verify(email, token).andExpect(status().isBadRequest());
        reject(complete(email, "s".repeat(43)));
        releaseCooldown();
        String fresh = issued(email);
        reject(complete(email, token));
        confirm(email, fresh).andExpect(status().isNoContent());
    }

    private List<MockHttpServletResponse> race(Callable<ResultActions> call) throws Exception {
        var start = new CountDownLatch(1);
        Callable<MockHttpServletResponse> submission = () -> {
            start.await();
            return call.call().andReturn().getResponse();
        };
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(submission);
            var second = workers.submit(submission);
            start.countDown();
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        }
    }

    private void assertPasswordChanged(String email, String session) throws Exception {
        String access = JsonPath.read(session, "$.accessToken");
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access)).andExpect(status().isUnauthorized());
        String refresh = JsonPath.read(session, "$.refreshToken");
        postJson("/auth/user/refresh", "{\"refreshToken\":\"" + refresh + "\"}").andExpect(status().isUnauthorized());
        login(email, "Before123!").andExpect(status().isUnauthorized());
        login(email, "After123!").andExpect(status().isOk());
    }

    private String stored(User owner) {
        return jdbc.queryForObject("select code_hash from password_reset_codes where user_id=?", String.class, owner.getId());
    }

    private void releaseCooldown() {
        jdbc.update("update security_rate_limits set expires_at=current_timestamp where tokens=0");
    }

    private void sendOtp(String email) throws Exception {
        postJson(ROOT + "/otp/send", "{\"email\":\"" + email + "\"}").andExpect(status().isAccepted())
                .andExpect(content().string("")).andExpect(header().string("Cache-Control", "no-store"));
    }

    private String issuedOtp(String email) throws Exception {
        sendOtp(email);
        return deliveredCode(email, "[0-9]{6}");
    }

    private ResultActions verify(String email, String code) throws Exception {
        return postJson(ROOT + "/otp/verify", "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}");
    }

    private String verifiedToken(String email, String pin) throws Exception {
        var response = verify(email, pin).andExpect(status().isOk()).andExpect(jsonPath("$.expiresIn").value(300))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
        String token = JsonPath.read(response.getContentAsString(), "$.resetToken");
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        return token;
    }

    private ResultActions complete(String email, String token) throws Exception {
        return complete(email, token, "After123!");
    }

    private ResultActions complete(String email, String token, String password) throws Exception {
        return postJson(ROOT + "/otp/complete", "{\"email\":\"" + email + "\",\"resetToken\":\"" + token
                + "\",\"newPassword\":\"" + password + "\"}");
    }

    private void reject(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PASSWORD_RESET_CODE"));
    }

    private User account() {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@dgsw.hs.kr").name("Fixture")
                .nickname("Fixture").password(encoder.encode("Before123!")).grade(UserGrade.BRONZE).build());
    }

    private String issued(String email) throws Exception {
        send(email);
        return deliveredCode(email, "[0-9a-f]{32}");
    }

    private String deliveredCode(String email, String format) throws Exception {
        var message = deliveries.poll(5, TimeUnit.SECONDS);
        assertThat(message).isNotNull();
        assertThat(message.getTo()).containsExactly(email.trim().toLowerCase(java.util.Locale.ROOT));
        var matcher = Pattern.compile("\\b" + format + "\\b").matcher(message.getText());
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
