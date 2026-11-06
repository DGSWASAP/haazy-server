package com.haazy.org.backend.ai.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AiRequestLimiter {
    private final long intervalNanos;
    private final Map<Long, Long> nextRequests = new HashMap<>();
    private final Semaphore concurrent;

    public AiRequestLimiter(@Value("${app.ai.min-request-interval:10s}") Duration interval,
            @Value("${app.ai.max-concurrent-requests:2}") int concurrency) {
        if (interval.isNegative() || concurrency < 1) throw new IllegalArgumentException("Invalid AI request limits");
        intervalNanos = interval.toNanos();
        concurrent = new Semaphore(concurrency);
    }

    public synchronized Permit acquire(Long userId) {
        long now = System.nanoTime();
        nextRequests.values().removeIf(expiry -> now - expiry >= 0);
        if (nextRequests.containsKey(userId) || !concurrent.tryAcquire()) {
            throw new BusinessException(ErrorCode.AI_RATE_LIMITED);
        }
        nextRequests.put(userId, now + intervalNanos);
        return new Permit(concurrent);
    }

    public static final class Permit implements AutoCloseable {
        private final Semaphore semaphore;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Permit(Semaphore semaphore) { this.semaphore = semaphore; }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) semaphore.release();
        }
    }
}
