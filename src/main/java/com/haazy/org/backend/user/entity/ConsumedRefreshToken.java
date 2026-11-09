package com.haazy.org.backend.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "consumed_refresh_tokens")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConsumedRefreshToken {

    @Id
    @Column(name = "token_hash", length = 64)
    private String tokenHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private RefreshSession session;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    public ConsumedRefreshToken(String tokenHash, RefreshSession session) {
        this.tokenHash = tokenHash;
        this.session = session;
        this.expiresAt = session.getExpiresAt();
    }
}
