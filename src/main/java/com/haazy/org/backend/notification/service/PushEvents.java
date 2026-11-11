package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.notification.entity.PushTypes.Kind;

import java.util.List;

public final class PushEvents {
    private PushEvents() {}

    public record ErrandEvent(
            String key,
            Kind kind,
            Long errandId,
            Long referenceId,
            Long actionId,
            Long actorId,
            List<Long> recipients) {}
}
