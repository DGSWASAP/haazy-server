package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.notification.config.PushProperties;
import com.haazy.org.backend.notification.entity.*;
import com.haazy.org.backend.notification.entity.PushTypes.Kind;
import com.haazy.org.backend.notification.repository.*;
import com.haazy.org.backend.settings.service.NotificationPreferenceService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PushOutbox {
    private final NotificationRepository notifications;
    private final PushDeviceRepository devices;
    private final NotificationPreferenceService preferences;
    private final PushDeliveryRepository deliveries;
    private final Clock clock;
    private final PushProperties properties;

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(
            String key,
            Kind kind,
            Long context,
            Long reference,
            Long action,
            Long actor,
            Collection<Long> recipients) {
        Instant now = clock.instant();
        for (Long recipient : new LinkedHashSet<>(recipients)) {
            if (recipient == null
                    || recipient.equals(actor)
                    || notifications.findByEventKeyAndRecipientId(key, recipient).isPresent())
                continue;
            var event =
                    notifications.saveAndFlush(
                            new Notification(
                                    key,
                                    recipient,
                                    actor,
                                    kind,
                                    context,
                                    reference,
                                    action,
                                    now,
                                    now.plusSeconds(properties.getTtlSeconds())));
            var settings = preferences.permission(recipient, kind.category());
            if (!settings.enabled()) continue;
            for (var device : devices.findByUser_IdOrderByUpdatedAtDescIdDesc(recipient)) {
                var session = device.getSession();
                if (device.getToken() == null
                        || !device.getSwitches().allows(kind.category())
                        || !session.getExpiresAt().isAfter(now)
                        || session.getSecurityVersion() != device.getUser().getSecurityVersion()
                        || device.getUpdatedAt()
                                .isBefore(now.minus(Duration.ofDays(properties.getStaleDays()))))
                    continue;
                deliveries.save(new PushDelivery(event, device, settings.version(), now));
            }
        }
    }
}
