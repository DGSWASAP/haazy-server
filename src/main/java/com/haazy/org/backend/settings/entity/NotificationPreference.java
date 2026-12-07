package com.haazy.org.backend.settings.entity;

import com.haazy.org.backend.notification.entity.PushSwitches;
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

  @Embedded
  @AttributeOverride(name = "enabled", column = @Column(name = "push_enabled", nullable = false))
  private PushSwitches switches = new PushSwitches();

  @Column(name = "notice_enabled", nullable = false)
  private boolean noticeEnabled = true;

  public NotificationPreference(Long userId) {
    this.userId = userId;
  }

  public void update(Boolean push, Boolean chat, Boolean errand, Boolean notice) {
    switches.update(push, chat, errand);
    if (notice != null) noticeEnabled = notice;
  }
}
