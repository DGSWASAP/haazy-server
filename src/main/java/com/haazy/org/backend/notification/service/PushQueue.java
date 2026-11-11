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
            Work work =
                    tx.execute(
                            s -> {
                                var d = deliveries.lock(id).orElse(null);
                                Instant now = clock.instant();
                                if (d == null || !due(d, now)) return null;
                                if (!d.getNotification().getExpiresAt().isAfter(now)) {
                                    d.finish(DeliveryState.EXPIRED, "EXPIRED", now, null);
                                    return null;
                                }
                                if (d.getAttempts() >= properties.getMaxAttempts()) {
                                    d.finish(DeliveryState.FAILED, "RETRY_EXHAUSTED", now, null);
                                    return null;
                                }
                                var device = eligibility.device(d);
                                if (device == null) {
                                    d.finish(
                                            DeliveryState.SKIPPED, "NO_LONGER_ELIGIBLE", now, null);
                                    return null;
                                }
                                String claim = UUID.randomUUID().toString();
                                d.claim(claim, now.plusSeconds(properties.getLeaseSeconds()));
                                var n = d.getNotification();
                                return new Work(
                                        d.getId(),
                                        claim,
                                        d.getDeviceId(),
                                        d.getBindingVersion(),
                                        device.getTokenHash(),
                                        device.getToken(),
                                        new PushSender.Message(
                                                n.getEventId(),
                                                n.getRecipientId(),
                                                n.getKind(),
                                                n.getContextId(),
                                                n.getReferenceId(),
                                                n.getActionId(),
                                                n.getExpiresAt()));
                            });
            if (work != null) return Optional.of(work);
        }
        return Optional.empty();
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
                            long seconds =
                                    Math.max(
                                            60L << Math.min(8, d.getAttempts() - 1),
                                            result.retryAfter().getSeconds());
                            Instant next =
                                    now.plusSeconds(
                                            seconds + ThreadLocalRandom.current().nextInt(31));
                            d.finish(
                                    d.getAttempts() >= properties.getMaxAttempts()
                                            ? DeliveryState.FAILED
                                            : DeliveryState.RETRY,
                                    d.getAttempts() >= properties.getMaxAttempts()
                                            ? "RETRY_EXHAUSTED"
                                            : result.code(),
                                    now,
                                    next);
                        }
                    }
                });
    }

    public void skip(Work work) {
        tx.executeWithoutResult(
                s ->
                        deliveries
                                .lock(work.id())
                                .filter(d -> owns(d, work))
                                .ifPresent(
                                        d ->
                                                d.finish(
                                                        DeliveryState.SKIPPED,
                                                        "NO_LONGER_ELIGIBLE",
                                                        clock.instant(),
                                                        null)));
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
