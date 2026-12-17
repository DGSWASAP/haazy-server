package com.haazy.org.backend.point;

import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.point.dto.SignupPointResult;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.entity.SignupPointGrant;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.point.repository.SignupPointGrantRepository;
import com.haazy.org.backend.point.service.SignupPointEmailKey;
import com.haazy.org.backend.point.service.SignupPointService;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.dto.AdminUserDto;
import com.haazy.org.backend.user.entity.EmailVerification;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.EmailVerificationRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.AdminUserService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:signup-points;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "app.info.terms-url=https://example.invalid/terms#child-safety",
        "app.info.terms-version=test-v2"
})
@AutoConfigureMockMvc
class SignupPointIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired UserRepository users;
    @Autowired EmailVerificationRepository verifications;
    @Autowired PointTransactionRepository points;
    @Autowired SignupPointGrantRepository grants;
    @Autowired SignupPointService signupPoints;
    @Autowired AdminUserService adminUsers;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtProvider jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void recordsTheCurrentPolicyAndRejectsMissingOrStaleAgreementBeforeConsumingToken() throws Exception {
        mvc.perform(get("/api/info/public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.terms.status").value("CONFIGURED"))
                .andExpect(jsonPath("$.terms.url").value("https://example.invalid/terms#child-safety"))
                .andExpect(jsonPath("$.termsVersion").value("test-v2"));
        String email = email();
        String token = verified(email);
        String withoutTerms = body(email, token).replace(",\"termsVersion\":\"test-v2\"", "");
        mvc.perform(post("/auth/user/signup").contentType(MediaType.APPLICATION_JSON)
                .content(withoutTerms)).andExpect(status().isBadRequest());
        mvc.perform(post("/auth/user/signup").contentType(MediaType.APPLICATION_JSON)
                .content(withoutTerms.replaceFirst("}", ",\"termsVersion\":\"old\"}")))
                .andExpect(status().isBadRequest());
        assertThat(users.findByEmail(email)).isEmpty();
        mvc.perform(post("/auth/user/signup").contentType(MediaType.APPLICATION_JSON)
                .content(body(email, token)))
                .andExpect(status().isCreated());
        User saved = users.findByEmail(email).orElseThrow();
        assertThat(saved.getAcceptedTermsVersion()).isEqualTo("test-v2");
        assertThat(saved.getTermsAcceptedAt()).isNotNull();
    }

    @Test
    void verifiedSignupCreatesOneHundredSpendablePointsAndMatchingGrant() throws Exception {
        String email = email();
        String token = verified(email);
        var receipt = signup(email, token).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.signupBonusPoints").value(100))
                .andExpect(jsonPath("$.signupBonusStatus").value("PAID"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.emailHash").doesNotExist())
                .andReturn().getResponse();
        var createdAt = json.readTree(receipt.getContentAsByteArray()).get("createdAt").stringValue();

        User user = users.findByEmail(email).orElseThrow();
        assertThat(points.balance(user.getId())).isEqualTo(100);
        var grant = grants.findById(SignupPointEmailKey.of(email)).orElseThrow();
        assertThat(grant.getState()).isEqualTo(SignupPointGrant.State.PAID);
        assertThat(grant.getOriginalUserId()).isEqualTo(user.getId());
        var transaction = points.findById(grant.getPointTransactionId()).orElseThrow();
        assertThat(transaction.getAmount()).isEqualTo(100);
        assertThat(transaction.getReferenceKey()).isEqualTo("signup:" + grant.getEmailHash());
        assertThat(transaction.getCreatedAt()).isEqualTo(grant.getAwardedAt());
        mvc.perform(get("/api/users/me").header("Authorization", bearer(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pointBalance").value(100))
                .andExpect(jsonPath("$.createdAt").value(createdAt));
        mvc.perform(get("/api/points/me/summary").header("Authorization", bearer(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.confirmedBalance").value(100))
                .andExpect(jsonPath("$.availableBalance").value(100))
                .andExpect(jsonPath("$.reservedPoints").value(0));
        assertThat(jdbc.queryForObject("select count(*) from email_verifications where email=?", Long.class, email)).isZero();
    }

    @Test
    void repeatedRequestCannotCreditAgainOrReuseConsumedVerification() throws Exception {
        String email = email();
        String token = verified(email);
        signup(email, token).andExpect(status().isCreated());
        signup(email, token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMAIL_VERIFICATION_REQUIRED"));
        User user = users.findByEmail(email).orElseThrow();
        assertThat(points.balance(user.getId())).isEqualTo(100);
        assertThat(jdbc.queryForObject("select count(*) from point_transactions where user_id=?", Long.class, user.getId())).isEqualTo(1);
    }

    @Test
    void simultaneousSignupHasOneAccountAndOneAward() throws Exception {
        String email = email();
        String token = verified(email);
        var start = new CountDownLatch(1);
        List<Integer> results;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var calls = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                return signup(email, token).andReturn().getResponse().getStatus();
            })).toList();
            start.countDown();
            results = List.of(calls.get(0).get(15, TimeUnit.SECONDS), calls.get(1).get(15, TimeUnit.SECONDS));
        }
        assertThat(results).contains(201);
        assertThat(results.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(results).allMatch(s -> s == 201 || s == 400 || s == 409);
        User user = users.findByEmail(email).orElseThrow();
        assertThat(points.balance(user.getId())).isEqualTo(100);
        assertThat(jdbc.queryForObject("select count(*) from signup_point_grants where email_hash=?", Long.class, SignupPointEmailKey.of(email))).isEqualTo(1);
    }

    @Test
    void parallelInternalRetriesAreSerializedByUserLock() throws Exception {
        User user = user(email(), UserGrade.BRONZE);
        var start = new CountDownLatch(1);
        List<SignupPointResult> results;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var calls = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                return transaction().execute(s -> signupPoints.awardForVerifiedSignup(user.getId()));
            })).toList();
            start.countDown();
            results = List.of(calls.get(0).get(15, TimeUnit.SECONDS), calls.get(1).get(15, TimeUnit.SECONDS));
        }
        assertThat(results).extracting(SignupPointResult::awardedPoints).containsExactlyInAnyOrder(100L, 0L);
        assertThat(points.balance(user.getId())).isEqualTo(100);
    }

    @Test
    void deletingAndRejoiningWithCaseVariantPreservesEmailAwardHistory() throws Exception {
        String email = email();
        signup(email, verified(email)).andExpect(status().isCreated());
        var first = users.findByEmail(email).orElseThrow();
        var before = grants.findById(SignupPointEmailKey.of(email)).orElseThrow();
        User admin = user(email(), UserGrade.ADMIN);
        adminUsers.delete(email, admin.getId());
        assertThat(points.existsById(before.getPointTransactionId())).isFalse();
        assertThat(grants.existsById(before.getEmailHash())).isTrue();

        signup(email.toUpperCase(java.util.Locale.ROOT), verified(email)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.signupBonusPoints").value(0))
                .andExpect(jsonPath("$.signupBonusStatus").value("ALREADY_PAID"));
        var rejoined = users.findByEmail(email).orElseThrow();
        assertThat(rejoined.getId()).isNotEqualTo(first.getId());
        assertThat(points.balance(rejoined.getId())).isZero();
        var after = grants.findById(before.getEmailHash()).orElseThrow();
        assertThat(after.getOriginalUserId()).isEqualTo(first.getId());
        assertThat(after.getAwardedAt()).isEqualTo(before.getAwardedAt());
        assertThat(after.getPointTransactionId()).isEqualTo(before.getPointTransactionId());
    }

    @Test
    void unknownLegacyHistoryIsNotTreatedAsUnpaidEvenAfterRejoining() throws Exception {
        String email = email();
        User legacy = user(email, UserGrade.BRONZE);
        points.saveAndFlush(new PointTransaction(legacy, 500, "기존 잔액", LocalDateTime.now()));
        grants.saveAndFlush(SignupPointGrant.historyUnknown(SignupPointEmailKey.of(email), legacy.getId(), LocalDateTime.now()));
        User admin = user(email(), UserGrade.ADMIN);
        adminUsers.delete(email, admin.getId());

        signup(email, verified(email)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.signupBonusPoints").value(0))
                .andExpect(jsonPath("$.signupBonusStatus").value("HISTORY_UNKNOWN"));
        assertThat(points.balance(users.findByEmail(email).orElseThrow().getId())).isZero();
        assertThat(grants.findById(SignupPointEmailKey.of(email)).orElseThrow().getState())
                .isEqualTo(SignupPointGrant.State.HISTORY_UNKNOWN);
    }

    @Test
    void unverifiedOrNonSchoolRequestsCannotCreateAccountOrPoints() throws Exception {
        String email = email();
        signup(email, "unverified").andExpect(status().isBadRequest());
        signup("not-school-" + UUID.randomUUID() + "@example.com", "unverified").andExpect(status().isBadRequest());
        assertThat(users.existsByEmail(email)).isFalse();
        assertThat(grants.existsById(SignupPointEmailKey.of(email))).isFalse();
    }

    @Test
    void expiredVerificationIsNotUsedToMintPoints() throws Exception {
        String email = email();
        String token = verified(email);
        jdbc.update("update email_verifications set verified_until=? where email=?", LocalDateTime.now().minusMinutes(1), email);
        signup(email, token).andExpect(status().isBadRequest());
        assertThat(users.existsByEmail(email)).isFalse();
        assertThat(grants.existsById(SignupPointEmailKey.of(email))).isFalse();
    }

    @Test
    void failedLedgerWriteRollsBackAccountAndVerificationAndCanRetry() throws Exception {
        String email = email();
        String token = verified(email);
        jdbc.execute("alter table point_transactions add constraint reject_signup_amount check (reference_key is null or reference_key <> 'signup:"
                + SignupPointEmailKey.of(email) + "')");
        try {
            signup(email, token).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
        } finally {
            jdbc.execute("alter table point_transactions drop constraint reject_signup_amount");
        }
        assertRolledBack(email);
        signup(email, token).andExpect(status().isCreated()).andExpect(jsonPath("$.signupBonusPoints").value(100));
        assertThat(points.balance(users.findByEmail(email).orElseThrow().getId())).isEqualTo(100);
    }

    @Test
    void failedGrantWriteRollsBackTheLedgerAsWellAsSignup() throws Exception {
        String email = email();
        String token = verified(email);
        long ledgerCount = points.count();
        jdbc.execute("alter table signup_point_grants add constraint reject_paid_grant check (email_hash <> '"
                + SignupPointEmailKey.of(email) + "')");
        try {
            signup(email, token).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
        } finally {
            jdbc.execute("alter table signup_point_grants drop constraint reject_paid_grant");
        }
        assertRolledBack(email);
        assertThat(points.count()).isEqualTo(ledgerCount);
        signup(email, token).andExpect(status().isCreated());
    }

    @Test
    void loginAndAdminCreatedUsersDoNotIssueAnotherBonus() throws Exception {
        String email = email();
        signup(email, verified(email)).andExpect(status().isCreated());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/auth/user/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"Password1!\"}"))
                    .andExpect(status().isOk());
        }
        assertThat(points.balance(users.findByEmail(email).orElseThrow().getId())).isEqualTo(100);
        var managed = adminUsers.create(new AdminUserDto.CreateRequest(email(), "Password1!", "관리계정", "관리계정", UserGrade.BRONZE));
        assertThat(points.balance(managed.id())).isZero();
        assertThat(grants.existsById(SignupPointEmailKey.of(managed.email()))).isFalse();
    }

    @Test
    void internalAwardMustJoinAnExistingTransaction() {
        User user = user(email(), UserGrade.BRONZE);
        assertThatThrownBy(() -> signupPoints.awardForVerifiedSignup(user.getId()))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThat(points.balance(user.getId())).isZero();
    }

    @Test
    void creditAmountAndAuthorityAreNotTakenFromSignupBody() throws Exception {
        String email = email();
        String token = verified(email);
        mvc.perform(post("/auth/user/signup").contentType(MediaType.APPLICATION_JSON)
                .content(body(email, token).replace("}", ",\"signupBonusPoints\":999999,\"grade\":\"ADMIN\",\"pointBalance\":999999}")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.grade").value("BRONZE"))
                .andExpect(jsonPath("$.signupBonusPoints").value(100));
        assertThat(points.balance(users.findByEmail(email).orElseThrow().getId())).isEqualTo(100);
    }

    @Test
    void swaggerDocumentsSignupBonusAndFailureContracts() throws Exception {
        String spec = mvc.perform(get("/v3/api-docs/haazy").header("Authorization", adminBearer(users, jwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/auth/user/signup'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/auth/user/signup'].post.description").value(org.hamcrest.Matchers.containsString("HISTORY_UNKNOWN")))
                .andExpect(jsonPath("$.paths['/auth/user/signup'].post.responses['400'].content['application/json'].schema['$ref']").value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.paths['/auth/user/signup'].post.responses['409'].content['application/json'].schema['$ref']").value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.paths['/auth/user/signup'].post.responses['500'].content['application/json'].schema['$ref']").value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.components.schemas.SignupResponse.properties.signupBonusPoints").exists())
                .andExpect(jsonPath("$.components.schemas.SignupResponse.properties.signupBonusStatus").exists())
                .andReturn().getResponse().getContentAsString();
        Files.createDirectories(Path.of("build/api-docs"));
        Files.writeString(Path.of("build/api-docs/haazy-signup-points.json"), spec);
    }

    void assertRolledBack(String email) {
        assertThat(users.existsByEmail(email)).isFalse();
        assertThat(grants.existsById(SignupPointEmailKey.of(email))).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from email_verifications where email=?", Long.class, email)).isEqualTo(1);
    }

    User user(String email, UserGrade grade) {
        return users.saveAndFlush(User.builder().email(email).name("테스트").nickname("테스트")
                .password(encoder.encode("Password1!")).grade(grade).build());
    }

    String email() { return "signup-" + UUID.randomUUID() + "@dgsw.hs.kr"; }
    String bearer(User user) { return "Bearer " + jwt.createAccessToken(user); }

    String verified(String email) throws Exception {
        String token = UUID.randomUUID().toString();
        var record = new EmailVerification(email);
        record.issueCode("test-code-hash", LocalDateTime.now(), LocalDateTime.now().plusMinutes(1));
        record.markVerified(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8))), LocalDateTime.now().plusMinutes(15));
        verifications.saveAndFlush(record);
        return token;
    }

    ResultActions signup(String email, String token) throws Exception {
        return mvc.perform(post("/auth/user/signup").contentType(MediaType.APPLICATION_JSON).content(body(email, token)));
    }

    String body(String email, String token) {
        return "{\"email\":\"" + email + "\",\"emailVerificationToken\":\"" + token
                + "\",\"password\":\"Password1!\",\"name\":\"학생\",\"nickname\":\"학생\",\"termsVersion\":\"test-v2\"}";
    }

    TransactionTemplate transaction() {
        var template = new TransactionTemplate(transactionManager);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return template;
    }
}
