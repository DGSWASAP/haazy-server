package com.haazy.org.backend.block.entity;

import com.haazy.org.backend.user.entity.User;

import jakarta.persistence.*;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

@Entity
@Table(
        name = "user_blocks",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_block_pair",
                        columnNames = {"blocker_id", "blocked_id"}),
        indexes = @Index(name = "idx_block_owner_created", columnList = "blocker_id,created_at,id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserBlock {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "blocker_id",
            nullable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_block_blocker"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User blocker;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "blocked_id",
            nullable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_block_blocked"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User blocked;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public UserBlock(User blocker, User blocked, Instant createdAt) {
        this.blocker = blocker;
        this.blocked = blocked;
        this.createdAt = createdAt;
    }
}
