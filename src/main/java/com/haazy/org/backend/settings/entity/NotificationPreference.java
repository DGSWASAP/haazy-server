package com.haazy.org.backend.settings.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "notification_preferences")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationPreference {
  @Id
  @Column(name = "user_id")
  private Long userId;

  @Column(name = "push_enabled", nullable = false)
  private boolean pushEnabled = true;

  @Column(name = "chat_enabled", nullable = false)
  private boolean chatEnabled = true;

  @Column(name = "errand_enabled", nullable = false)
  private boolean errandEnabled = true;

  @Column(name = "chat_epoch", nullable = false)
  private long chatEpoch;

  @Column(name = "errand_epoch", nullable = false)
  private long errandEpoch;

  public NotificationPreference(Long userId) {
    this.userId = userId;
  }

  public void update(Boolean push, Boolean chat, Boolean errand) {
    if (push != null && pushEnabled != push) {
      pushEnabled = push;
      chatEpoch++;
      errandEpoch++;
    }
    if (chat != null && chatEnabled != chat) {
      chatEnabled = chat;
      chatEpoch++;
    }
    if (errand != null && errandEnabled != errand) {
      errandEnabled = errand;
      errandEpoch++;
    }
  }
}
