package com.haazy.org.backend.notification.entity;

import com.haazy.org.backend.notification.entity.PushTypes.Platform;
import com.haazy.org.backend.user.entity.*;

import jakarta.persistence.*;

import lombok.*;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

@Entity
@Table(
        name = "push_devices",
        uniqueConstraints = {
            @UniqueConstraint(name = "uk_push_installation", columnNames = "installation_id"),
            @UniqueConstraint(name = "uk_push_token_hash", columnNames = "token_hash")
        },
        indexes = @Index(name = "idx_push_devices_owner", columnList = "user_id,updated_at,id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PushDevice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    @Column(name = "row_version", nullable = false)
    private long rowVersion;

    @Column(name = "installation_id", nullable = false, length = 36, updatable = false)
    private String installationId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_push_device_user"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "session_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_push_device_session"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private RefreshSession session;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Platform platform;

    @Column(name = "fcm_token", length = 4096)
    private String token;

    @Column(name = "token_hash", length = 64)
    private String tokenHash;

    @Column(name = "binding_version", nullable = false)
    private long bindingVersion;

    @Embedded private PushSwitches switches = new PushSwitches();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public PushDevice(String installationId) {
        this.installationId = installationId;
    }

    public void bind(
            User user,
            RefreshSession session,
            Platform platform,
            String token,
            String hash,
            Instant now) {
        boolean ownerChanged = this.user != null && !this.user.getId().equals(user.getId());
        if (this.token == null
                || !token.equals(this.token)
                || this.session == null
                || !this.session.getId().equals(session.getId())
                || this.platform != platform) bindingVersion++;
        if (ownerChanged) switches = new PushSwitches();
        this.user = user;
        this.session = session;
        this.platform = platform;
        this.token = token;
        this.tokenHash = hash;
        this.updatedAt = now;
    }
}
