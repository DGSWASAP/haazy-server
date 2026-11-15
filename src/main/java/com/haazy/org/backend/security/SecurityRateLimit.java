package com.haazy.org.backend.security;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** Schema mapping for the atomic JDBC limiter. Keys contain hashes, never email addresses or IPs. */
@Entity
@Table(name = "security_rate_limits", indexes = @Index(name = "idx_security_rate_limit_expiry", columnList = "expires_at"))
class SecurityRateLimit {
    @Id
    @Column(name = "bucket_key", length = 64)
    private String bucketKey;

    @Column(nullable = false)
    private double tokens;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
}
