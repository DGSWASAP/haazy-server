package com.haazy.org.backend.security;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Atomic counters shared by every instance using the same database; no per-node quota multiplication. */
@Component
@RequiredArgsConstructor
public class SharedRequestLimiter {

    private final JdbcTemplate jdbc;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean fixedWindow(String scope, String subject, int limit, Duration window) {
        long micros = window.toNanos() / 1000;
        String key = key(scope, subject);
        String sql = """
                update security_rate_limits
                set tokens = case when expires_at <= current_timestamp(6) then ? else tokens - 1 end,
                    updated_at = current_timestamp(6),
                    expires_at = case when expires_at <= current_timestamp(6)
                        then timestampadd(microsecond, ?, current_timestamp(6)) else expires_at end
                where bucket_key = ? and (expires_at <= current_timestamp(6) or tokens >= 1)
                """;
        return acquire(key, limit, micros, () -> jdbc.update(sql, limit - 1, micros, key));
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean tokenBucket(String scope, String subject, double permitsPerSecond, int burst) {
        String key = key(scope, subject);
        double perMicro = permitsPerSecond / 1_000_000d;
        long ttlMicros = Math.max(300_000_000L, (long) Math.ceil(burst / permitsPerSecond * 1_000_000));
        String available = "least(?, tokens + greatest(0, timestampdiff(microsecond, updated_at, current_timestamp(6))) * cast(? as decimal(20,10)))";
        String sql = "update security_rate_limits set tokens = " + available + " - 1, "
                + "updated_at = current_timestamp(6), expires_at = timestampadd(microsecond, ?, current_timestamp(6)) "
                + "where bucket_key = ? and " + available + " >= 1";
        return acquire(key, burst, ttlMicros,
                () -> jdbc.update(sql, burst, perMicro, ttlMicros, key, burst, perMicro));
    }

    private boolean acquire(String key, int capacity, long ttlMicros, java.util.function.IntSupplier update) {
        try {
            if (update.getAsInt() > 0) {
                return true;
            }
            try {
                jdbc.update("""
                        insert into security_rate_limits(bucket_key, tokens, updated_at, expires_at)
                        values (?, ?, current_timestamp(6), timestampadd(microsecond, ?, current_timestamp(6)))
                        """, key, capacity - 1, ttlMicros);
                return true;
            } catch (DuplicateKeyException raceOrExhausted) {
                // A competing node may have created this bucket after our first UPDATE.
                return update.getAsInt() > 0;
            }
        } catch (DataAccessException unavailable) {
            // Never silently fall back to independent in-memory quotas during an outage.
            throw new BusinessException(ErrorCode.SECURITY_STATE_UNAVAILABLE);
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void deleteExpired() {
        jdbc.update("delete from security_rate_limits where expires_at < current_timestamp(6) limit 1000");
    }

    static String key(String scope, String subject) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((scope + "\0" + subject).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
