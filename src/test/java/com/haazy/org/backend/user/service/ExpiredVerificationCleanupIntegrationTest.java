package com.haazy.org.backend.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import com.haazy.org.backend.user.entity.EmailVerification;
import com.haazy.org.backend.user.entity.PasswordResetCode;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.EmailVerificationRepository;
import com.haazy.org.backend.user.repository.PasswordResetCodeRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
        "spring.datasource.url=${SECURITY_TEST_DB_URL:jdbc:h2:mem:expired-verifications;MODE=MariaDB;DB_CLOSE_DELAY=-1}",
        "spring.datasource.driver-class-name=${SECURITY_TEST_DB_DRIVER:org.h2.Driver}",
        "spring.datasource.username=${SECURITY_TEST_DB_USER:sa}",
        "spring.datasource.password=${SECURITY_TEST_DB_PASSWORD:}",
        "spring.jpa.properties.hibernate.dialect=${SECURITY_TEST_DB_DIALECT:org.hibernate.dialect.H2Dialect}"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ExpiredVerificationCleanupIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-12-12T15:00:00Z");
    private static final Instant CUTOFF = NOW.minus(Duration.ofDays(1));
    private static final LocalDateTime LOCAL = LocalDateTime.ofInstant(CUTOFF, ZoneId.systemDefault());

    @Autowired ExpiredVerificationCleanup cleanup;
    @Autowired EmailVerificationRepository signup;
    @Autowired PasswordResetCodeRepository resets;
    @Autowired UserRepository users;
    @Autowired PlatformTransactionManager manager;
    @MockitoSpyBean Clock clock;

    @BeforeEach
    void freezeTime() {
        doReturn(NOW).when(clock).instant();
    }

    @Test
    void onlyCompleteExpiryMetadataCanBeCleanedAfterAllDeadlines() {
        var expired = signup.saveAndFlush(email(LOCAL));
        var confirmed = email(LOCAL.minusMinutes(15));
        confirmed.markVerified("old", LOCAL);
        signup.saveAndFlush(confirmed);
        var recent = signup.saveAndFlush(email(LOCAL.plusSeconds(1)));
        var validCode = signup.saveAndFlush(email(LOCAL.plusDays(1).plusMinutes(1)));
        var validToken = email(LOCAL);
        validToken.markVerified("active", LOCAL.plusDays(1).plusMinutes(15));
        var cooldown = email(LOCAL.plusSeconds(1));
        cooldown.expireCode(LOCAL);
        var uncertain = email(LOCAL);
        uncertain.markVerified("unknown-expiry", null);
        signup.saveAllAndFlush(List.of(validToken, cooldown, uncertain));

        cleanup.purge();
        cleanup.purge();
        assertThat(signup.findById(expired.getId())).isEmpty();
        assertThat(signup.findById(confirmed.getId())).isEmpty();
        for (var retained : List.of(recent, validCode, validToken, cooldown, uncertain)) {
            assertThat(signup.findById(retained.getId())).isPresent();
        }
    }

    @Test
    void expiredResetRemovalPreservesTheAccountAndAllowsAnotherIssue() {
        var expired = reset(CUTOFF);
        var recent = reset(CUTOFF.plusSeconds(1));
        var valid = reset(NOW.plusSeconds(600));
        cleanup.purge();
        cleanup.purge();
        assertThat(resets.findById(expired)).isEmpty();
        assertThat(users.findById(expired)).isPresent();
        assertThat(resets.findById(recent)).isPresent();
        assertThat(resets.findById(valid)).isPresent();
        tx().executeWithoutResult(status -> issue(expired, NOW.plusSeconds(600)));
        cleanup.purge();
        assertThat(resets.findById(expired)).isPresent();
    }

    @Test
    void renewalsCommittedByAnotherTransactionAfterSelectionSurviveTheDelete() {
        var row = signup.saveAndFlush(email(LOCAL));
        var account = reset(CUTOFF);
        var batch = PageRequest.of(0, 100);
        var sentBefore = LOCAL.minusSeconds(EmailVerificationService.RESEND_SECONDS);
        try (var writer = Executors.newSingleThreadExecutor()) {
            tx().executeWithoutResult(status -> {
                var emailIds = signup.expiredIds(LOCAL, sentBefore, batch);
                var userIds = resets.expiredUserIds(CUTOFF, batch);
                assertThat(emailIds).contains(row.getId());
                assertThat(userIds).contains(account);
                var renewed = writer.submit(() -> tx().executeWithoutResult(other -> {
                    var current = signup.findByEmailForUpdate(row.getEmail()).orElseThrow();
                    current.issueCode("renewed", LOCAL.plusDays(1), LOCAL.plusDays(1).plusMinutes(1));
                    issue(account, NOW.plusSeconds(600));
                }));
                try {
                    renewed.get(10, TimeUnit.SECONDS);
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
                assertThat(signup.deleteStillExpired(emailIds, LOCAL, sentBefore)).isZero();
                assertThat(resets.deleteStillExpired(userIds, CUTOFF)).isZero();
            });
        }
        cleanup.purge();
        assertThat(signup.findById(row.getId()).orElseThrow().getCodeHash()).isEqualTo("renewed");
        assertThat(resets.findById(account).orElseThrow().isUsable(NOW, users.findById(account)
                .orElseThrow().getSecurityVersion())).isTrue();
    }

    @Test
    void aRunIsBoundedAndTheNextRunMakesProgress() {
        var rows = signup.saveAllAndFlush(IntStream.range(0, 101).mapToObj(i -> email(LOCAL)).toList());
        var ids = rows.stream().map(EmailVerification::getId).toList();
        cleanup.purge();
        assertThat(signup.findAllById(ids)).hasSize(1);
        cleanup.purge();
        assertThat(signup.findAllById(ids)).isEmpty();
    }

    private EmailVerification email(LocalDateTime expires) {
        var row = new EmailVerification(UUID.randomUUID() + "@example.com");
        row.issueCode("temporary", expires.minusMinutes(1), expires);
        return row;
    }

    private Long reset(Instant expires) {
        var account = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .name("테스트").nickname("테스트").grade(UserGrade.BRONZE).password("unused").build());
        tx().executeWithoutResult(status -> issue(account.getId(), expires));
        return account.getId();
    }

    private void issue(Long id, Instant expires) {
        var account = users.findByIdForUpdate(id).orElseThrow();
        var row = resets.findForUpdate(id).orElseGet(() -> new PasswordResetCode(account));
        row.issue("temporary", expires);
        resets.save(row);
    }

    private TransactionTemplate tx() {
        var tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx;
    }
}
