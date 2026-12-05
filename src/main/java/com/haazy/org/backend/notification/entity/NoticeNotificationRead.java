package com.haazy.org.backend.notification.entity;

import com.haazy.org.backend.notice.entity.Notice;
import com.haazy.org.backend.user.entity.User;
import jakarta.persistence.*;
import java.io.Serializable;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "notice_notification_reads")
@IdClass(NoticeNotificationRead.Key.class)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NoticeNotificationRead {
    public record Key(Long user, Long notice) implements Serializable {}

    @Id
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Id
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "notice_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Notice notice;

    @Column(name = "read_at", nullable = false)
    private Instant readAt;
}
