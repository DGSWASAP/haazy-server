package com.haazy.org.backend.chat.security;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 사용자별 토큰 버킷. 같은 사용자의 여러 소켓/탭이 하나의 한도를 공유한다.
 * 메모리 안에서만 동작하므로 DB I/O를 추가하지 않는다. (인스턴스별 한도)
 */
public class ChatRateLimiter {

    private static final int PURGE_THRESHOLD = 10_000;
    private static final long IDLE_NANOS = 5L * 60 * 1_000_000_000L;

    private final double refillPerNano;
    private final double burst;
    private final ConcurrentHashMap<Long, Bucket> buckets = new ConcurrentHashMap<>();

    public ChatRateLimiter(double permitsPerSecond, int burst) {
        this.refillPerNano = Math.max(0.001, permitsPerSecond) / 1_000_000_000d;
        this.burst = Math.max(1, burst);
    }

    /** @return 허용되면 true, 한도를 넘으면 false */
    public boolean tryAcquire(Long userId) {
        long now = System.nanoTime();
        if (buckets.size() > PURGE_THRESHOLD) {
            purge(now);
        }
        Bucket bucket = buckets.computeIfAbsent(userId, key -> new Bucket(burst, now));
        synchronized (bucket) {
            bucket.tokens = Math.min(burst, bucket.tokens + (now - bucket.lastRefill) * refillPerNano);
            bucket.lastRefill = now;
            if (bucket.tokens < 1) {
                return false;
            }
            bucket.tokens -= 1;
            return true;
        }
    }

    private void purge(long now) {
        buckets.entrySet().removeIf(entry -> {
            Bucket bucket = entry.getValue();
            synchronized (bucket) {
                return now - bucket.lastRefill > IDLE_NANOS;
            }
        });
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefill;

        private Bucket(double tokens, long lastRefill) {
            this.tokens = tokens;
            this.lastRefill = lastRefill;
        }
    }
}
