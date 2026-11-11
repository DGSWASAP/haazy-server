package com.haazy.org.backend.settings.repository;

import com.haazy.org.backend.settings.entity.NotificationPreference;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationPreferenceRepository
    extends JpaRepository<NotificationPreference, Long> {}
