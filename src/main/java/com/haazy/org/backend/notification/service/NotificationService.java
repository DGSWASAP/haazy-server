package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.notification.config.PushProperties;
import com.haazy.org.backend.notification.dto.NotificationDto.*;
import com.haazy.org.backend.notification.entity.*;
import com.haazy.org.backend.notification.repository.*;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.user.entity.RefreshSession;
import com.haazy.org.backend.user.repository.RefreshSessionRepository;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.util.*;
import java.util.function.Supplier;

@Service
public class NotificationService {
    public static final int MAX_DEVICES = 10;
    private final PushRegistryRepository registry;
    private final PushDeviceRepository devices;
    private final RefreshSessionRepository sessions;
    private final Clock clock;
    private final PushProperties properties;
    private final TransactionTemplate writes;

    public NotificationService(
            PushRegistryRepository registry,
            PushDeviceRepository devices,
            RefreshSessionRepository sessions,
            Clock clock,
            PushProperties properties,
            PlatformTransactionManager tx) {
        this.registry = registry;
        this.devices = devices;
        this.sessions = sessions;
        this.clock = clock;
        this.properties = properties;
        writes = new TransactionTemplate(tx);
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        writes.executeWithoutResult(s -> registry.initialize());
    }

    public Device register(JwtPrincipal actor, UUID installation, Register request) {
        if (actor.sessionId() == null) throw new BusinessException(ErrorCode.PUSH_LOGIN_REQUIRED);
        if (request == null
                || request.platform() == null
                || request.token() == null
                || request.token().isEmpty()
                || request.token().length() > 4096
                || request.token().chars().anyMatch(c -> c < 33 || c > 126)) throw invalid();
        return write(
                () -> {
                    lock();
                    var session =
                            sessions.findById(actor.sessionId())
                                    .filter(
                                            s ->
                                                    s.getUser().getId().equals(actor.id())
                                                            && active(s))
                                    .orElseThrow(
                                            () ->
                                                    new BusinessException(
                                                            ErrorCode.PUSH_LOGIN_REQUIRED));
                    var device = devices.findByInstallationId(installation.toString()).orElse(null);
                    String hash = hash(request.token());
                    if (device != null
                            && !device.getUser().getId().equals(actor.id())
                            && active(device.getSession())) {
                        throw conflict();
                    }
                    var previous = devices.findByTokenHash(hash).orElse(null);
                    if (previous != null
                            && (device == null || !previous.getId().equals(device.getId()))) {
                        if (!previous.getUser().getId().equals(actor.id())
                                && active(previous.getSession())) {
                            throw conflict();
                        }
                        devices.delete(previous);
                        devices.flush();
                    }
                    boolean newOwner =
                            device == null || !device.getUser().getId().equals(actor.id());
                    if (newOwner && devices.countByUser_Id(actor.id()) >= MAX_DEVICES)
                        throw new BusinessException(ErrorCode.PUSH_DEVICE_LIMIT);
                    if (device == null) device = new PushDevice(installation.toString());
                    device.bind(
                            session.getUser(),
                            session,
                            request.platform(),
                            request.token(),
                            hash,
                            clock.instant());
                    return Device.from(devices.saveAndFlush(device), true, properties.isEnabled());
                });
    }

    @Transactional(readOnly = true)
    public List<Device> devices(Long actor) {
        return devices.findByUser_IdOrderByUpdatedAtDescIdDesc(actor).stream()
                .map(
                        d ->
                                Device.from(
                                        d,
                                        d.getToken() != null && active(d.getSession()),
                                        properties.isEnabled()))
                .toList();
    }

    public Device updateDevice(Long actor, UUID installation, Update update) {
        requireUpdate(update);
        return write(
                () -> {
                    lock();
                    var d = owned(actor, installation);
                    d.getSwitches()
                            .update(update.enabled(), update.chatEnabled(), update.errandEnabled());
                    devices.flush();
                    return Device.from(
                            d,
                            d.getToken() != null && active(d.getSession()),
                            properties.isEnabled());
                });
    }

    public void unregister(Long actor, UUID installation) {
        write(
                () -> {
                    lock();
                    var d = devices.findByInstallationId(installation.toString()).orElse(null);
                    if (d != null) {
                        if (!d.getUser().getId().equals(actor)) throw notFound();
                        devices.delete(d);
                    }
                    return null;
                });
    }

    private boolean active(RefreshSession s) {
        return s.getExpiresAt().isAfter(clock.instant())
                && s.getSecurityVersion() == s.getUser().getSecurityVersion();
    }

    private PushDevice owned(Long actor, UUID installation) {
        return devices.findByInstallationId(installation.toString())
                .filter(d -> d.getUser().getId().equals(actor))
                .orElseThrow(this::notFound);
    }

    private void lock() {
        if (registry.acquire() == null)
            throw new IllegalStateException("Missing push registry migration");
    }

    private <T> T write(Supplier<T> body) {
        try {
            return writes.execute(s -> body.get());
        } catch (DataIntegrityViolationException
                | ObjectOptimisticLockingFailureException failure) {
            throw conflict();
        }
    }

    private void requireUpdate(Update u) {
        if (u == null || u.empty()) throw invalid();
    }

    private BusinessException invalid() {
        return new BusinessException(ErrorCode.VALIDATION_FAILED);
    }

    private BusinessException conflict() {
        return new BusinessException(ErrorCode.PUSH_DEVICE_CONFLICT);
    }

    private BusinessException notFound() {
        return new BusinessException(ErrorCode.PUSH_DEVICE_NOT_FOUND);
    }

    private String hash(String token) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
