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
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicUpdate
@Table(name = "users")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(name = "google_subject", unique = true, length = 255)
    private String googleSubject;

    @Column(name = "naver_subject", unique = true, length = 255)
    private String naverSubject;

    @Column(nullable = false, length = 255)
    private String password;

    @Column(name = "security_version", nullable = false)
    private long securityVersion;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(nullable = false, length = 50)
    private String nickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserGrade grade;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void setCreatedAt() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void setUpdatedAt() {
        updatedAt = LocalDateTime.now();
    }

    public void update(String name, String nickname, UserGrade grade) {
        if (name != null && !name.isBlank()) {
            this.name = name;
        }
        if (nickname != null && !nickname.isBlank()) {
            this.nickname = nickname;
        }
        if (grade != null) {
            this.grade = grade;
        }
    }

    public void updateProfile(String name, String nickname) {
        update(name, nickname, null);
    }

    public void changePassword(String encodedPassword) {
        this.password = encodedPassword;
        this.securityVersion++;
    }

    public void linkGoogleAccount(String subject) {
        if (googleSubject != null && !googleSubject.equals(subject)) {
            throw new IllegalStateException("이미 다른 Google 계정에 연결되어 있습니다.");
        }
        this.googleSubject = subject;
    }

    public void linkNaverAccount(String subject) {
        if (naverSubject != null && !naverSubject.equals(subject)) {
            throw new IllegalStateException("이미 다른 네이버 계정에 연결되어 있습니다.");
        }
        this.naverSubject = subject;
    }
}
