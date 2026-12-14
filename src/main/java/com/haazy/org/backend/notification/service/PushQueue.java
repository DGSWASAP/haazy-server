package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.notification.config.PushProperties;
import com.haazy.org.backend.notification.entity.*;
import com.haazy.org.backend.notification.entity.PushTypes.DeliveryState;
import com.haazy.org.backend.notification.repository.*;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class PushQueue {
    public record Work(
            Long id,
            String claimId,
            Long deviceId,
            long bindingVersion,
            String tokenHash,
            String token,
            PushSender.Message message) {
        @Override
        public String toString() {
            return "PushWork[id=" + id + ",credentials=<redacted>]";
        }
    }

    private final PushDeliveryRepository deliveries;
    private final PushDeviceRepository devices;
    private final PushEligibility eligibility;
    private final Clock clock;
    private final PushProperties properties;
    private final TransactionTemplate tx;

    public PushQueue(
            PushDeliveryRepository deliveries,
            PushDeviceRepository devices,
            PushEligibility eligibility,
            Clock clock,
            PushProperties properties,
            PlatformTransactionManager manager) {
        this.deliveries = deliveries;
        this.devices = devices;
        this.eligibility = eligibility;
        this.clock = clock;
        this.properties = properties;
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Optional<Work> claim() {
        var candidates =
                tx.execute(
                        s ->
                                deliveries.due(
                                        List.of(DeliveryState.PENDING, DeliveryState.RETRY),
                                        DeliveryState.SENDING,
                                        clock.instant(),
                                        PageRequest.of(0, 100)));
        for (Long id : Objects.requireNonNull(candidates)) {
            Work work = tx.execute(status -> claimDelivery(id));
            if (work != null) {
                return Optional.of(work);
            }
        }
        return Optional.empty();
    }

    private Work claimDelivery(Long id) {
        var delivery = deliveries.lock(id).orElse(null);
        Instant now = clock.instant();
        if (delivery == null || !due(delivery, now)) {
            return null;
        }
        var notification = delivery.getNotification();
        if (!notification.getExpiresAt().isAfter(now)) {
            delivery.finish(DeliveryState.EXPIRED, "EXPIRED", now, null);
            return null;
        }
        if (delivery.getAttempts() >= properties.getMaxAttempts()) {
            delivery.finish(DeliveryState.FAILED, "RETRY_EXHAUSTED", now, null);
            return null;
        }
        var device = eligibility.device(delivery);
        if (device == null) {
            delivery.finish(DeliveryState.SKIPPED, "NO_LONGER_ELIGIBLE", now, null);
            return null;
        }

        String claimId = UUID.randomUUID().toString();
        delivery.claim(claimId, now.plusSeconds(properties.getLeaseSeconds()));
        return new Work(
                delivery.getId(),
                claimId,
                delivery.getDeviceId(),
                delivery.getBindingVersion(),
                device.getTokenHash(),
                device.getToken(),
                new PushSender.Message(
                        notification.getEventId(),
                        notification.getRecipientId(),
                        notification.getKind(),
                        notification.getContextId(),
                        notification.getReferenceId(),
                        notification.getActionId(),
                        notification.getExpiresAt()));
    }

    public boolean stillEligible(Work work) {
        return Boolean.TRUE.equals(
                tx.execute(
                        s ->
                                deliveries
                                        .findById(work.id())
                                        .filter(
                                                d ->
                                                        owns(d, work)
                                                                && d.getLeaseUntil()
                                                                        .isAfter(clock.instant())
                                                                && d.getNotification()
                                                                        .getExpiresAt()
                                                                        .isAfter(clock.instant())
                                                                && eligibility.device(d) != null)
                                        .isPresent()));
    }

    public void complete(Work work, PushSender.Result result) {
        tx.executeWithoutResult(
                s -> {
                    var d = deliveries.lock(work.id()).orElse(null);
                    if (d == null || !owns(d, work)) return;
                    Instant now = clock.instant();
                    switch (result.outcome()) {
                        case ACCEPTED -> d.finish(DeliveryState.ACCEPTED, null, now, null);
                        case UNREGISTERED -> {
                            devices.invalidate(
                                    work.deviceId(), work.bindingVersion(), work.tokenHash());
                            d.finish(DeliveryState.FAILED, "UNREGISTERED", now, null);
                        }
                        case PERMANENT -> d.finish(DeliveryState.FAILED, result.code(), now, null);
                        case RETRY -> {
                            Instant expiresAt = d.getNotification().getExpiresAt();
                            if (!expiresAt.isAfter(now)) {
                                d.finish(DeliveryState.EXPIRED, "EXPIRED", now, null);
                                return;
                            }
                            long seconds =
                                    Math.max(
                                            60L << Math.min(8, d.getAttempts() - 1),
                                            result.retryAfter().getSeconds());
                            Instant next =
                                    now.plusSeconds(
                                            seconds + ThreadLocalRandom.current().nextInt(31));
                            // At expiry claimDelivery only records EXPIRED. It never sends early.
                            if (next.isAfter(expiresAt)) next = expiresAt;
                            boolean exhausted = d.getAttempts() >= properties.getMaxAttempts();
                            d.finish(
                                    exhausted ? DeliveryState.FAILED : DeliveryState.RETRY,
                                    exhausted ? "RETRY_EXHAUSTED" : result.code(),
                                    now,
                                    next);
                        }
                    }
                });
    }

    public void skip(Work work) {
        tx.executeWithoutResult(status -> {
            var delivery = deliveries.lock(work.id()).orElse(null);
            if (delivery == null || !owns(delivery, work)) return;
            Instant now = clock.instant();
            if (!delivery.getNotification().getExpiresAt().isAfter(now)) {
                delivery.finish(DeliveryState.EXPIRED, "EXPIRED", now, null);
                return;
            }
            // The next worker may reclaim an expired lease and recheck eligibility and retry limits.
            if (!delivery.getLeaseUntil().isAfter(now)) return;
            delivery.finish(DeliveryState.SKIPPED, "NO_LONGER_ELIGIBLE", now, null);
        });
    }

    private boolean owns(PushDelivery d, Work w) {
        return d.getState() == DeliveryState.SENDING && w.claimId().equals(d.getClaimId());
    }

    private boolean due(PushDelivery d, Instant now) {
        return (d.getState() == DeliveryState.PENDING || d.getState() == DeliveryState.RETRY)
                ? !d.getNextAttemptAt().isAfter(now)
                : d.getState() == DeliveryState.SENDING
                        && d.getLeaseUntil() != null
                        && !d.getLeaseUntil().isAfter(now);
    }
}
