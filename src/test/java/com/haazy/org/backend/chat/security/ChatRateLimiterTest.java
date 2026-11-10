package com.haazy.org.backend.chat.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ChatRateLimiterTest {

    @Test
    void allowsABurstThenRejectsUntilTokensRefill() {
        ChatRateLimiter limiter = new ChatRateLimiter(0.001, 3);

        assertThat(limiter.tryAcquire(1L)).isTrue();
        assertThat(limiter.tryAcquire(1L)).isTrue();
        assertThat(limiter.tryAcquire(1L)).isTrue();
        assertThat(limiter.tryAcquire(1L)).isFalse();
    }

    @Test
    void usersHaveIndependentBuckets() {
        ChatRateLimiter limiter = new ChatRateLimiter(0.001, 1);

        assertThat(limiter.tryAcquire(1L)).isTrue();
        assertThat(limiter.tryAcquire(1L)).isFalse();
        assertThat(limiter.tryAcquire(2L)).isTrue();
    }

    @Test
    void refillsOverTime() throws InterruptedException {
        ChatRateLimiter limiter = new ChatRateLimiter(200, 1);

        assertThat(limiter.tryAcquire(1L)).isTrue();
        assertThat(limiter.tryAcquire(1L)).isFalse();
        Thread.sleep(50);
        assertThat(limiter.tryAcquire(1L)).isTrue();
    }
}
