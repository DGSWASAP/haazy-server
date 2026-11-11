package com.haazy.org.backend.settings.service;

import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.settings.dto.SettingsDto.*;
import com.haazy.org.backend.settings.entity.NotificationPreference;
import com.haazy.org.backend.settings.repository.NotificationPreferenceRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationPreferenceService {
  private final NotificationPreferenceRepository preferences;
  private final UserRepository users;

  public enum Category {
    CHAT,
    ERRAND
  }

  @Transactional
  public Preferences get(Long userId) {
    lockUser(userId);
    return Preferences.from(load(userId));
  }

  @Transactional
  public Preferences update(Long userId, PreferencePatch request) {
    if (request.pushEnabled() == null
        && request.chatEnabled() == null
        && request.errandEnabled() == null)
      throw new BusinessException(ErrorCode.VALIDATION_FAILED);
    lockUser(userId);
    var p = load(userId);
    p.update(request.pushEnabled(), request.chatEnabled(), request.errandEnabled());
    preferences.flush();
    return Preferences.from(p);
  }

  /**
   * Dispatchers must call immediately before sending, including retries. This is not OS permission.
   */
  @Transactional(readOnly = true)
  public boolean allowsPush(Long userId, Category category) {
    java.util.Objects.requireNonNull(category, "category");
    if (!users.existsById(userId)) return false;
    var p = preferences.findById(userId).orElse(null);
    return p == null
        || (p.isPushEnabled()
            && (category == Category.CHAT ? p.isChatEnabled() : p.isErrandEnabled()));
  }

  private NotificationPreference load(Long userId) {
    return preferences
        .findById(userId)
        .orElseGet(() -> preferences.saveAndFlush(new NotificationPreference(userId)));
  }

  private void lockUser(Long id) {
    users.findByIdForUpdate(id).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
  }
}
