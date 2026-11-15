package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.notification.config.PushProperties;
import com.haazy.org.backend.notification.repository.*;

import lombok.RequiredArgsConstructor;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.time.*;

@Service
@RequiredArgsConstructor
public class PushCleanup {
    private final PushRegistryRepository registry;
    private final PushDeviceRepository devices;
    private final NotificationRepository notifications;
    private final PushProperties properties;
    private final Clock clock;

    @Scheduled(
            fixedDelayString = "${app.push.cleanup-delay-ms:3600000}",
            initialDelayString = "${app.push.cleanup-initial-delay-ms:60000}")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void clean() {
        var now = clock.instant();
        notifications.deleteOld(now.minus(Duration.ofDays(properties.getRetentionDays())));
        registry.acquire();
        devices.deleteStale(now.minus(Duration.ofDays(properties.getStaleDays())));
    }
}
