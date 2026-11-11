package com.haazy.org.backend.point;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.point.repository.WithdrawalPointReceiptRepository;
import com.haazy.org.backend.point.service.WithdrawalPointService;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:withdrawal-point;MODE=MariaDB;DB_CLOSE_DELAY=-1")
class WithdrawalPointIntegrationTest {

    @Autowired WithdrawalPointService service;
    @Autowired UserRepository users;
    @Autowired PointTransactionRepository points;
    @Autowired WithdrawalPointReceiptRepository receipts;
    @Autowired PlatformTransactionManager manager;

    @Test
    void concurrentRetriesWriteOneDebitAndOneReceipt() throws Exception {
        User user = user();
        credit(user, 100, null);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> recordAfter(start, user));
            var second = pool.submit(() -> recordAfter(start, user));
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertThat(points.balance(user.getId())).isZero();
        assertThat(points.findByUser_Id(user.getId(), org.springframework.data.domain.Pageable.unpaged()))
                .extracting(PointTransaction::getAmount).containsExactlyInAnyOrder(100L, -100L);
        assertThat(receipts.findById(user.getId())).hasValueSatisfying(r -> assertThat(r.getAmount()).isEqualTo(100));
    }

    @Test
    void rechecksBalanceAfterWaitingForConcurrentAccountWriter() throws Exception {
        User user = user();
        credit(user, 100, null);
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var writer = pool.submit(() -> tx().executeWithoutResult(status -> {
                users.findByIdForUpdate(user.getId()).orElseThrow();
                locked.countDown();
                await(release);
                credit(user, 20, null);
            }));
            try {
                await(locked);
                var attempt = pool.submit(() -> {
                    started.countDown();
                    assertThatThrownBy(() -> record(user, 100)).isInstanceOfSatisfying(
                            BusinessException.class, ex -> assertThat(ex.getErrorCode())
                                    .isEqualTo(ErrorCode.WITHDRAWAL_CONFIRMATION_CHANGED));
                });
                await(started);
                release.countDown();
                writer.get(10, TimeUnit.SECONDS);
                attempt.get(10, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
        }
        assertThat(points.balance(user.getId())).isEqualTo(120);
        assertThat(receipts.findById(user.getId())).isEmpty();
    }

    @Test
    void ledgerFailureRollsBackReceiptAndOuterAccountChanges() {
        User user = user();
        credit(user, 100, "withdrawal:" + user.getId());

        assertThatThrownBy(() -> tx().executeWithoutResult(status -> {
            users.findByIdForUpdate(user.getId()).orElseThrow().update("임시 이름", null, null);
            service.recordForfeiture(user.getId(), 100);
        })).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(points.balance(user.getId())).isEqualTo(100);
        assertThat(receipts.findById(user.getId())).isEmpty();
        assertThat(users.findById(user.getId()).orElseThrow().getName()).isEqualTo("테스트");
    }

    @Test
    void recordsZeroBalanceWithoutCreatingAnInvalidZeroLedgerEntry() {
        User user = user();
        record(user, 0);
        record(user, 0);
        assertThat(receipts.findById(user.getId())).hasValueSatisfying(r -> assertThat(r.getAmount()).isZero());
        assertThat(points.findByUser_Id(user.getId(), org.springframework.data.domain.Pageable.unpaged())).isEmpty();
    }

    private void recordAfter(CountDownLatch start, User user) {
        await(start);
        record(user, 100);
    }

    private void record(User user, long balance) {
        tx().executeWithoutResult(status -> service.recordForfeiture(user.getId(), balance));
    }

    private TransactionTemplate tx() {
        var template = new TransactionTemplate(manager);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return template;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }

    private User user() {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.com")
                .password("test-only-placeholder").name("테스트").nickname("테스트").grade(UserGrade.BRONZE).build());
    }

    private void credit(User user, long amount, String reference) {
        points.saveAndFlush(new PointTransaction(user, amount, "테스트 적립", LocalDateTime.now(), reference));
    }
}
