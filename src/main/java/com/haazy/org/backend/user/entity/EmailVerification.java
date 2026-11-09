package com.haazy.org.backend.user.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "email_verifications")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailVerification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(name = "code_hash", nullable = false, length = 100)
    private String codeHash;

    @Column(name = "code_expires_at", nullable = false)
    private LocalDateTime codeExpiresAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_sent_at", nullable = false)
    private LocalDateTime lastSentAt;

    @Column(name = "signup_token_hash", length = 64)
    private String signupTokenHash;

    @Column(name = "verified_until")
    private LocalDateTime verifiedUntil;

    public EmailVerification(String email) {
        this.email = email;
    }

    public void issueCode(String hash, LocalDateTime now, LocalDateTime expiresAt) {
        codeHash = hash;
        codeExpiresAt = expiresAt;
        attempts = 0;
        lastSentAt = now;
        signupTokenHash = null;
        verifiedUntil = null;
    }

    public boolean hasValidSignupToken(LocalDateTime now) {
        return signupTokenHash != null && verifiedUntil != null && verifiedUntil.isAfter(now);
    }

    public void recordFailedAttempt() {
        attempts++;
    }

    public void expireCode(LocalDateTime now) {
        codeHash = "";
        if (codeExpiresAt.isAfter(now)) {
            codeExpiresAt = now;
        }
    }

    public void markVerified(String tokenHash, LocalDateTime until) {
        signupTokenHash = tokenHash;
        verifiedUntil = until;
    }

    public void restore(
            String codeHash,
            LocalDateTime codeExpiresAt,
            int attempts,
            LocalDateTime lastSentAt,
            String signupTokenHash,
            LocalDateTime verifiedUntil
    ) {
        this.codeHash = codeHash;
        this.codeExpiresAt = codeExpiresAt;
        this.attempts = attempts;
        this.lastSentAt = lastSentAt;
        this.signupTokenHash = signupTokenHash;
        this.verifiedUntil = verifiedUntil;
    }
}
