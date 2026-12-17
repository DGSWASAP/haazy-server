package com.haazy.org.backend.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.math.BigInteger;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.ColumnDefault;

@Entity
@DynamicUpdate
@Table(name = "users")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class User {

    public static final String WITHDRAWN_NICKNAME = "탈퇴한 사용자";
    private static final SecureRandom ALIAS_RANDOM = new SecureRandom();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(name = "google_subject", unique = true, length = 255)
    private String googleSubject;

    @Column(nullable = false, length = 255)
    private String password;

    @Column(name = "security_version", nullable = false)
    private long securityVersion;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false, length = 50)
    private String nickname;

    @Column(name = "accepted_terms_version", length = 64, updatable = false)
    private String acceptedTermsVersion;

    @Column(name = "terms_accepted_at", updatable = false)
    private Instant termsAcceptedAt;

    @Builder.Default
    @ColumnDefault("'default'")
    @Column(name = "avatar_id", nullable = false, length = 16)
    private String avatarId = "default";

    @Builder.Default
    @ColumnDefault("''")
    @Column(nullable = false, length = 500)
    private String introduction = "";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserGrade grade;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    @PrePersist
    void setCreatedAt() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        }
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void setUpdatedAt() {
        updatedAt = LocalDateTime.now();
    }

    public void update(String name, String nickname, UserGrade grade) {
        if (name != null && !name.isBlank()) {
            this.name = name.strip();
        }
        if (nickname != null && !nickname.isBlank()) {
            this.nickname = nickname.strip();
        }
        if (grade != null) {
            this.grade = grade;
        }
    }

    public void updateProfile(String name, String nickname, String avatarId, String introduction) {
        update(name, nickname, null);
        if (avatarId != null) this.avatarId = avatarId;
        if (introduction != null) this.introduction = introduction.strip();
    }

    public void changePassword(String encodedPassword) {
        this.password = encodedPassword;
        increaseSecurityVersion();
    }

    public void increaseSecurityVersion() {
        securityVersion++;
    }

    public void linkGoogleAccount(String subject) {
        if (googleSubject != null && !googleSubject.equals(subject)) {
            throw new IllegalStateException("이미 다른 Google 계정에 연결되어 있습니다.");
        }
        this.googleSubject = subject;
    }

    public boolean isWithdrawn() {
        return withdrawnAt != null;
    }

    public static String newWithdrawnEmail() {
        // Legacy chat sender and participant columns allow 50 characters. 124 bits fit in 24 base-36 digits.
        String alias = new BigInteger(124, ALIAS_RANDOM).toString(36);
        return "withdrawn-" + alias + "@deleted.invalid";
    }

    public void withdraw(Instant now) {
        withdrawnAt = now;
        email = newWithdrawnEmail();
        googleSubject = null;
        password = "";
        name = WITHDRAWN_NICKNAME;
        nickname = WITHDRAWN_NICKNAME;
        avatarId = "default";
        introduction = "";
        grade = UserGrade.BRONZE;
        increaseSecurityVersion();
    }
}
