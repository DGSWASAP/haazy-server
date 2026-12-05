package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.chat.security.ChatSendLimiter;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(properties = {
        "spring.datasource.url=${SECURITY_TEST_DB_URL:jdbc:h2:mem:shared-limits;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000}",
        "spring.datasource.driver-class-name=${SECURITY_TEST_DB_DRIVER:org.h2.Driver}",
        "spring.datasource.username=${SECURITY_TEST_DB_USER:sa}",
        "spring.datasource.password=${SECURITY_TEST_DB_PASSWORD:}",
        "spring.jpa.properties.hibernate.dialect=${SECURITY_TEST_DB_DIALECT:org.hibernate.dialect.H2Dialect}"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SharedRequestLimiterIntegrationTest {
    @Autowired SharedRequestLimiter first;
    @Autowired JdbcTemplate jdbc;

    private SharedRequestLimiter anotherNode() {
        return new SharedRequestLimiter(new JdbcTemplate(jdbc.getDataSource()));
    }

    @Test
    void authenticationLimitsAreSharedAcrossIndependentServerObjects() {
        var nodeA = new AuthRequestLimiter("", first);
        var nodeB = new AuthRequestLimiter("", anotherNode());
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.101");
        for (int i = 0; i < 15; i++) {
            nodeA.checkEmailSend(request);
            nodeB.checkEmailSend(request);
        }
        assertThatThrownBy(() -> nodeA.checkEmailSend(request)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AUTH_RATE_LIMITED));
        assertThatThrownBy(() -> nodeB.checkEmailSend(request)).isInstanceOf(BusinessException.class);
    }

    @Test
    void independentChatLimitersCannotEachGrantTheirOwnBurst() {
        var nodeA = new ChatSendLimiter(first, 0.001, 3);
        var nodeB = new ChatSendLimiter(anotherNode(), 0.001, 3);
        assertThat(nodeA.tryAcquire(1L)).isTrue();
        assertThat(nodeB.tryAcquire(1L)).isTrue();
        assertThat(nodeA.tryAcquire(1L)).isTrue();
        assertThat(nodeB.tryAcquire(1L)).isFalse();
    }

    @Test
    void concurrentFirstRequestsCannotCreateExtraPermits() throws Exception {
        String scope = UUID.randomUUID().toString();
        var other = anotherNode();
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = IntStream.range(0, 32).mapToObj(i -> executor.submit(() -> {
                start.await();
                return (i % 2 == 0 ? first : other).fixedWindow(scope, "same-client", 10, Duration.ofMinutes(10));
            })).toList();
            start.countDown();
            int allowed = 0;
            for (var future : futures) {
                if (future.get(10, TimeUnit.SECONDS)) allowed++;
            }
            assertThat(allowed).isEqualTo(10);
        }
    }

    @Test
    void expiredWindowsResetAndInactiveBucketsAreRemoved() {
        String scope = UUID.randomUUID().toString();
        String key = SharedRequestLimiter.key(scope, "person@example.com");
        assertThat(first.fixedWindow(scope, "person@example.com", 1, Duration.ofMinutes(10))).isTrue();
        assertThat(anotherNode().fixedWindow(scope, "person@example.com", 1, Duration.ofMinutes(10))).isFalse();
        jdbc.update("update security_rate_limits set expires_at = timestampadd(second,-1,current_timestamp(6)) where bucket_key=?", key);
        assertThat(anotherNode().fixedWindow(scope, "person@example.com", 1, Duration.ofMinutes(10))).isTrue();
        assertThat(key).matches("[0-9a-f]{64}");
        jdbc.update("update security_rate_limits set expires_at = timestampadd(second,-1,current_timestamp(6)) where bucket_key=?", key);
        first.deleteExpired();
        assertThat(jdbc.queryForObject("select count(*) from security_rate_limits where bucket_key=?", Long.class, key)).isZero();
    }

    @Test
    void tokensRefillUsingDatabaseTimeAndScopesRemainIndependent() {
        String scope = UUID.randomUUID().toString();
        assertThat(first.tokenBucket(scope, "client", 1, 1)).isTrue();
        assertThat(anotherNode().tokenBucket(scope, "client", 1, 1)).isFalse();
        assertThat(first.tokenBucket(scope + ".other", "client", 1, 1)).isTrue();
        jdbc.update("update security_rate_limits set updated_at=timestampadd(second,-2,current_timestamp(6)) where bucket_key=?",
                SharedRequestLimiter.key(scope, "client"));
        var state = jdbc.queryForMap("select tokens, updated_at, current_timestamp(6) as db_now, timestampdiff(microsecond,updated_at,current_timestamp(6)) as age from security_rate_limits where bucket_key=?",
                SharedRequestLimiter.key(scope, "client"));
        assertThat(anotherNode().tokenBucket(scope, "client", 1, 1)).as(state.toString()).isTrue();
    }

    @Test
    void databaseFailureRejectsRequestsInsteadOfGrantingLocalQuotas() {
        var broken = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource("jdbc:invalid:unavailable"));
        var unavailable = new SharedRequestLimiter(broken);
        assertThatThrownBy(() -> unavailable.fixedWindow("login", "client", 1, Duration.ofMinutes(10)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.SECURITY_STATE_UNAVAILABLE));
    }
}
