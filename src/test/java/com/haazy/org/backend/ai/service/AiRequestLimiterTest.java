package com.haazy.org.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class AiRequestLimiterTest {
    @Test
    void enforcesUserCooldownEvenAfterCompletedRequest() {
        var limiter = new AiRequestLimiter(Duration.ofSeconds(10), 2);
        limiter.acquire(1L).close();
        expectLimited(() -> limiter.acquire(1L));
        limiter.acquire(2L).close();
    }

    @Test
    void zeroCooldownAllowsNextRequestAfterClosingPermit() {
        var limiter = new AiRequestLimiter(Duration.ZERO, 1);
        limiter.acquire(1L).close();
        limiter.acquire(1L).close();
    }

    @Test
    void exhaustedConcurrencyDoesNotChargeRejectedUserCooldown() {
        var limiter = new AiRequestLimiter(Duration.ofMinutes(1), 1);
        var first = limiter.acquire(1L);
        expectLimited(() -> limiter.acquire(2L));
        first.close();
        limiter.acquire(2L).close();
    }

    @Test
    void permitCloseIsIdempotentAndDoesNotIncreaseConcurrencyLimit() {
        var limiter = new AiRequestLimiter(Duration.ZERO, 1);
        var first = limiter.acquire(1L);
        first.close();
        first.close();
        try (var second = limiter.acquire(2L)) {
            expectLimited(() -> limiter.acquire(3L));
        }
        limiter.acquire(3L).close();
    }

    @Test
    void releasesConcurrencyAfterFailedWork() {
        var limiter = new AiRequestLimiter(Duration.ZERO, 1);
        assertThatThrownBy(() -> {
            try (var permit = limiter.acquire(1L)) {
                throw new IllegalStateException("failed generation");
            }
        }).isInstanceOf(IllegalStateException.class);
        limiter.acquire(2L).close();
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThatThrownBy(() -> new AiRequestLimiter(Duration.ofMillis(-1), 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AiRequestLimiter(Duration.ZERO, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void expectLimited(Runnable request) {
        assertThatThrownBy(request::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AI_RATE_LIMITED));
    }
}
