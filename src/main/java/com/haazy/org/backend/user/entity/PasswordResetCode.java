package com.haazy.org.backend.user.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "password_reset_codes")
@NoArgsConstructor
public class PasswordResetCode {
    @Id
    private Long userId;
    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;
    @Getter @Column(nullable = false, length = 64)
    private String codeHash;
    @Column(nullable = false)
    private Instant expiresAt;
    @Column(nullable = false)
    private int failures;
    @Column(nullable = false)
    private long securityVersion;

    public PasswordResetCode(User user) {
        this.user = user;
    }

    public void issue(String hash, Instant expiry) {
        codeHash = hash;
        expiresAt = expiry;
        failures = 0;
        securityVersion = user.getSecurityVersion();
    }

    public boolean isUsable(Instant now, long version) {
        return failures < 5 && expiresAt.isAfter(now) && securityVersion == version;
    }

    public void recordFailure() {
        failures++;
    }
}
