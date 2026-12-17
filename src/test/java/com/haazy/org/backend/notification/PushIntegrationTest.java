package com.haazy.org.backend.notification;

import static com.haazy.org.backend.notification.entity.PushTypes.DeliveryState.*;
import static com.haazy.org.backend.notification.entity.PushTypes.Kind.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.service.ChatRoomService;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandWorkflowDto.*;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.ResponseDecision;
import com.haazy.org.backend.errand.exception.ErrandReviewRequiredException;
import com.haazy.org.backend.errand.service.ErrandService;
import com.haazy.org.backend.errand.service.ErrandWorkflowService;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.image.service.ImageProcessor.PreparedImage;
import com.haazy.org.backend.notification.config.PushProperties;
import com.haazy.org.backend.notification.dto.NotificationDto.Register;
import com.haazy.org.backend.notification.dto.NotificationDto.Update;
import com.haazy.org.backend.notification.entity.Notification;
import com.haazy.org.backend.notification.entity.PushDelivery;
import com.haazy.org.backend.notification.entity.PushDevice;
import com.haazy.org.backend.notification.entity.PushTypes.Platform;
import com.haazy.org.backend.notification.repository.*;
import com.haazy.org.backend.notification.service.*;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.support.ApiDocumentationAuth;
import com.haazy.org.backend.settings.dto.SettingsDto.PreferencePatch;
import com.haazy.org.backend.settings.service.NotificationPreferenceService;
import com.haazy.org.backend.user.entity.RefreshSession;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:mobile-push;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
            "app.push.enabled=true",
            "app.push.project-id=haazy-push-test",
            "app.push.max-attempts=3",
            "app.push.poll-initial-delay-ms=3600000",
            "app.push.cleanup-initial-delay-ms=3600000",
            "app.errands.review-scan-enabled=false"
        })
@AutoConfigureMockMvc
@Import(PushIntegrationTest.TimeConfig.class)
class PushIntegrationTest {
    private static final String DEVICES = "/api/push/devices";
    private static final String PREFERENCES = "/api/users/me/notification-settings";

    @TestConfiguration
    static class TimeConfig {
        @Bean
        @Primary
        MutableClock pushTestClock() {
            return new MutableClock();
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> value = new AtomicReference<>(Instant.now());

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }

        @Override
        public Instant instant() {
            return value.get();
        }

        void advance(Duration duration) {
            value.updateAndGet(t -> t.plus(duration));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtProvider jwt;
    @Autowired UserRepository users;
    @Autowired RefreshSessionRepository sessions;
    @Autowired RefreshSessionService refreshSessions;
    @Autowired NotificationService registrations;
    @Autowired PushDeviceRepository devices;
    @Autowired NotificationPreferenceService preferences;
    @Autowired NotificationRepository notifications;
    @Autowired PushDeliveryRepository deliveries;
    @Autowired PushDispatcher dispatcher;
    @MockitoSpyBean PushQueue queue;
    @Autowired BlockService blocks;
    @Autowired PushProperties properties;
    @Autowired ChatService chat;
    @Autowired ChatRoomService rooms;
    @Autowired ErrandService errands;
    @Autowired ErrandWorkflowService workflow;
    @Autowired PointTransactionRepository points;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @MockitoBean PushSender sender;

    private User owner;
    private User peer;
    private JwtPrincipal ownerSession;
    private JwtPrincipal peerSession;

    @BeforeEach
    void seed() {
        notifications.deleteAllInBatch();
        devices.deleteAllInBatch();
        clock.value.set(Instant.now().truncatedTo(ChronoUnit.SECONDS));
        properties.setEnabled(true);
        owner = user("요청자");
        peer = user("수행자");
        ownerSession = session(owner);
        peerSession = session(peer);
        when(sender.send(any(), anyString())).thenReturn(PushSender.Result.accepted());
        if (jdbc.queryForObject("select count(*) from categories where id=1", Long.class) == 0) {
            jdbc.update("insert into categories(id,name,type) values(1,'심부름','ERRAND')");
        }
    }

    @Test
    void registrationRequiresASessionAndOmitsCredentialsFromItsResponse() throws Exception {
        UUID installation = UUID.randomUUID();
        String url = DEVICES + "/" + installation;
        String body =
                """
                {"platform":"ANDROID","token":"private-test-fcm-token"}
                """;
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        put(url).header("Authorization", "Bearer " + jwt.createAccessToken(owner))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("PUSH_LOGIN_REQUIRED"));
        mvc.perform(
                        put(url).header("Authorization", auth(owner, ownerSession))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installationId").value(installation.toString()))
                .andExpect(jsonPath("$.registered").value(true))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.sessionId").doesNotExist());
        mvc.perform(get(DEVICES).header("Authorization", auth(peer, peerSession)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete(url).header("Authorization", auth(peer, peerSession)))
                .andExpect(status().isNotFound());
        mvc.perform(
                        put(url).header("Authorization", auth(owner, ownerSession))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"platform":"IOS","token":"invalid whitespace"}
                                        """))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        patch(PREFERENCES)
                                .header("Authorization", auth(owner, ownerSession))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void registrationTimeMatchesTheDeviceListAfterReload() {
        clock.advance(Duration.ofNanos(123_456_789));
        var registered = registrations.register(
                peerSession, UUID.randomUUID(), new Register(Platform.IOS, "test-device"));

        var reloaded = registrations.devices(peer.getId()).getFirst();
        assertThat(registered.updatedAt()).isEqualTo(clock.instant().truncatedTo(ChronoUnit.MICROS));
        assertThat(reloaded.updatedAt()).isEqualTo(registered.updatedAt());
    }

    @Test
    void duplicateRegistrationPreservesPreferencesAndRotationChangesBinding() {
        UUID installation = register(peerSession, "initial-token");
        registrations.updateDevice(peer.getId(), installation, new Update(null, false, null));
        long originalVersion = device(installation).getBindingVersion();
        var repeated =
                registrations.register(
                        peerSession, installation, new Register(Platform.IOS, "initial-token"));
        assertThat(repeated.chatEnabled()).isFalse();
        assertThat(devices.count()).isEqualTo(1);
        assertThat(device(installation).getBindingVersion()).isEqualTo(originalVersion);

        registrations.register(
                peerSession, installation, new Register(Platform.IOS, "rotated-token"));
        assertThat(device(installation).getBindingVersion()).isGreaterThan(originalVersion);
        assertThat(registrations.devices(peer.getId()).getFirst().chatEnabled()).isFalse();
        registrations.unregister(peer.getId(), installation);
        registrations.unregister(peer.getId(), installation);
        assertThat(devices.count()).isZero();
    }

    @Test
    void concurrentRegistrationProducesOneDeviceAndEnforcesTheAccountLimit() throws Exception {
        UUID installation = UUID.randomUUID();
        var request = new Register(Platform.IOS, "same-token");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first =
                    pool.submit(() -> registrations.register(peerSession, installation, request));
            var second =
                    pool.submit(() -> registrations.register(peerSession, installation, request));
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
        }
        for (int i = 1; i < NotificationService.MAX_DEVICES; i++) {
            register(peerSession, "device-" + i);
        }
        assertThatThrownBy(() -> register(peerSession, "extra-device"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        failure ->
                                assertThat(failure.getErrorCode())
                                        .isEqualTo(ErrorCode.PUSH_DEVICE_LIMIT));
        assertThat(devices.count()).isEqualTo(NotificationService.MAX_DEVICES);
    }

    @Test
    void accountSwitchRequiresReleaseOfTheOldSessionAndSkipsItsQueuedAlert() throws Exception {
        UUID installation = UUID.randomUUID();
        var login = refreshSessions.issue(peer);
        var body =
                """
                {"platform":"IOS","token":"shared-device-token"}
                """;
        mvc.perform(
                        put(DEVICES + "/" + installation)
                                .header("Authorization", "Bearer " + login.accessToken())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk());
        var request = new Register(Platform.IOS, "shared-device-token");
        assertThatThrownBy(() -> registrations.register(ownerSession, UUID.randomUUID(), request))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        failure ->
                                assertThat(failure.getErrorCode())
                                        .isEqualTo(ErrorCode.PUSH_DEVICE_CONFLICT));
        send(room(), "새 채팅");
        mvc.perform(
                        post("/auth/user/logout")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"refreshToken\":\"" + login.refreshToken() + "\"}"))
                .andExpect(status().isNoContent());
        assertThat(devices.count()).isZero();
        registrations.register(ownerSession, installation, request);
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(onlyDelivery().getState()).isEqualTo(SKIPPED);
        verifyNoInteractions(sender);
    }

    @Test
    void committedChatQueuesOnlyTheRecipientAndRetryOfTheSameMessageQueuesOnce() {
        register(ownerSession, "sender-device");
        register(peerSession, "receiver-device");
        Long room = room();
        var request = new ChatMessageRequestDto(null, "비공개 채팅 본문", UUID.randomUUID());
        var first = chat.sendMessage(room, owner.getId(), request);
        assertThat(chat.sendMessage(room, owner.getId(), request).id()).isEqualTo(first.id());
        assertThat(notifications.count()).isEqualTo(1);
        assertThat(deliveries.count()).isEqualTo(1);
        verifyNoInteractions(sender);
        when(sender.send(any(), eq("receiver-device")))
                .thenAnswer(
                        call -> {
                            assertThat(
                                            TransactionSynchronizationManager
                                                    .isActualTransactionActive())
                                    .isFalse();
                            return PushSender.Result.accepted();
                        });
        assertThat(dispatcher.dispatchOne()).isTrue();
        var message = ArgumentCaptor.forClass(PushSender.Message.class);
        verify(sender).send(message.capture(), eq("receiver-device"));
        assertThat(message.getValue().recipientId()).isEqualTo(peer.getId());
        assertThat(message.getValue().referenceId()).isEqualTo(first.id());
        assertThat(message.getValue().kind()).isEqualTo(CHAT_MESSAGE);
        assertThat(onlyDelivery().getState()).isEqualTo(ACCEPTED);
        assertThat(dispatcher.dispatchOne()).isFalse();
    }

    @Test
    void rollbackLeavesNoDispatchableNotification() {
        register(peerSession, "receiver-device");
        Long room = room();
        var transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.executeWithoutResult(
                status -> {
                    send(room, "되돌릴 메시지");
                    assertThat(queue.claim()).isEmpty();
                    status.setRollbackOnly();
                });
        assertThat(notifications.count()).isZero();
        assertThat(deliveries.count()).isZero();
        verifyNoInteractions(sender);
    }

    @Test
    void readMessagesAndRemovedPhotosAreSkippedBeforeDispatch() {
        register(peerSession, "receiver-device");
        Long room = room();
        var text = send(room, "먼저 읽은 메시지");
        chat.markRead(room, peer.getId(), text.id());
        var photo =
                chat.sendPhoto(
                        room,
                        owner.getId(),
                        UUID.randomUUID(),
                        new PreparedImage(new byte[] {1, 2, 3}, 1, 1));
        chat.deletePhoto(room, photo.id(), owner.getId());
        assertThat(notifications.count()).isEqualTo(2);
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(deliveries.findAll()).extracting(PushDelivery::getState).containsOnly(SKIPPED);
        verifyNoInteractions(sender);
    }

    @Test
    void aQueuedPrivateAlertIsSkippedWhenTheRecipientBlocksTheSender() {
        register(peerSession, "receiver-device");
        send(room(), "차단 전에 대기한 알림");
        blocks.block(peer.getId(), owner.getId());
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(onlyDelivery().getState()).isEqualTo(SKIPPED);
        verifyNoInteractions(sender);
    }

    @Test
    void accountAndDevicePreferencesDoNotReplayMutedNotifications() throws Exception {
        UUID installation = register(peerSession, "receiver-device");
        Long room = room();
        setChatPreference(false);
        send(room, "계정에서 꺼둔 동안");
        assertThat(deliveries.count()).isZero();

        setChatPreference(true);
        send(room, "계정 설정 변경 전");
        setChatPreference(false);
        setChatPreference(true);
        assertThat(dispatcher.dispatchOne()).isFalse();

        send(room, "기기 설정 변경 전");
        registrations.updateDevice(peer.getId(), installation, new Update(null, false, null));
        registrations.updateDevice(peer.getId(), installation, new Update(null, true, null));
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(deliveries.findAll())
                .hasSize(2)
                .extracting(PushDelivery::getState)
                .containsOnly(SKIPPED);
        verifyNoInteractions(sender);

        send(room, "새 알림");
        preferences.update(peer.getId(), new PreferencePatch(null, null, false));
        assertThat(dispatcher.dispatchOne()).isTrue();
        verify(sender).send(any(), eq("receiver-device"));
    }

    private void setChatPreference(boolean enabled) throws Exception {
        mvc.perform(
                        patch(PREFERENCES)
                                .header("Authorization", auth(peer, peerSession))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"chatEnabled\":" + enabled + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chatEnabled").value(enabled));
    }

    @Test
    void providerRetryReusesEventIdentityAndHonorsDelay() {
        register(peerSession, "receiver-device");
        send(room(), "재시도할 알림");
        when(sender.send(any(), anyString()))
                .thenReturn(
                        PushSender.Result.retry("QUOTA", Duration.ofSeconds(90)),
                        PushSender.Result.accepted());
        assertThat(dispatcher.dispatchOne()).isTrue();
        var waiting = onlyDelivery();
        assertThat(waiting.getState()).isEqualTo(RETRY);
        assertThat(waiting.getNextAttemptAt()).isAfterOrEqualTo(clock.instant().plusSeconds(90));
        assertThat(dispatcher.dispatchOne()).isFalse();
        clock.advance(Duration.between(clock.instant(), waiting.getNextAttemptAt()));
        assertThat(dispatcher.dispatchOne()).isTrue();
        var sent = ArgumentCaptor.forClass(PushSender.Message.class);
        verify(sender, times(2)).send(sent.capture(), eq("receiver-device"));
        assertThat(sent.getAllValues())
                .hasSize(2)
                .allMatch(m -> m.eventId().equals(sent.getValue().eventId()));
        assertThat(onlyDelivery().getState()).isEqualTo(ACCEPTED);
    }

    @Test
    void providerDelayPastExpiryEndsTheDeliveryWithoutSendingAgain() {
        register(peerSession, "receiver-device");
        send(room(), "전송 대기 중 만료되는 알림");
        clock.advance(Duration.ofSeconds(properties.getTtlSeconds() - 60));
        when(sender.send(any(), anyString()))
                .thenReturn(PushSender.Result.retry("QUOTA", Duration.ofSeconds(90)));

        assertThat(dispatcher.dispatchOne()).isTrue();
        assertThat(onlyDelivery().getState()).isEqualTo(RETRY);
        clock.advance(Duration.ofSeconds(59));
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(onlyDelivery().getState()).isEqualTo(RETRY);

        clock.advance(Duration.ofSeconds(1));
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(onlyDelivery().getState()).isEqualTo(EXPIRED);
        assertThat(onlyDelivery().getAttempts()).isOne();
        verify(sender, times(1)).send(any(), anyString());
    }

    @Test
    void retryRequestedAsTheNotificationExpiresIsTerminal() {
        register(peerSession, "receiver-device");
        send(room(), "전송 처리 중 만료되는 알림");
        clock.advance(Duration.ofSeconds(properties.getTtlSeconds() - 1));
        when(sender.send(any(), anyString())).thenAnswer(call -> {
            clock.advance(Duration.ofSeconds(1));
            return PushSender.Result.retry("TRANSPORT", Duration.ofMinutes(1));
        });

        assertThat(dispatcher.dispatchOne()).isTrue();
        assertThat(onlyDelivery().getState()).isEqualTo(EXPIRED);
        assertThat(onlyDelivery().getLastError()).isEqualTo("EXPIRED");
        assertThat(dispatcher.dispatchOne()).isFalse();
        verify(sender, times(1)).send(any(), anyString());
    }

    @Test
    void retryStopsAtTheAttemptLimit() {
        register(peerSession, "receiver-device");
        send(room(), "발송 서비스 장애");
        when(sender.send(any(), anyString()))
                .thenReturn(PushSender.Result.retry("TRANSPORT", Duration.ZERO));
        for (int i = 1; i <= properties.getMaxAttempts(); i++) {
            assertThat(dispatcher.dispatchOne()).isTrue();
            var delivery = onlyDelivery();
            assertThat(delivery.getAttempts()).isEqualTo(i);
            clock.advance(Duration.between(clock.instant(), delivery.getNextAttemptAt()));
        }
        assertThat(onlyDelivery().getState()).isEqualTo(FAILED);
        assertThat(onlyDelivery().getLastError()).isEqualTo("RETRY_EXHAUSTED");
        assertThat(dispatcher.dispatchOne()).isFalse();
        verify(sender, times(properties.getMaxAttempts())).send(any(), anyString());
    }

    @Test
    void onlyOneWorkerClaimsTheDeliveryAndExpiredLeaseCanBeRecovered() throws Exception {
        register(peerSession, "receiver-device");
        send(room(), "발송 작업 재시작");
        PushQueue.Work first;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(queue::claim);
            var right = pool.submit(queue::claim);
            var results = List.of(left.get(10, TimeUnit.SECONDS), right.get(10, TimeUnit.SECONDS));
            assertThat(results.stream().flatMap(java.util.Optional::stream)).hasSize(1);
            first = results.stream().flatMap(java.util.Optional::stream).findFirst().orElseThrow();
        }
        assertThat(queue.claim()).isEmpty();
        clock.advance(Duration.ofSeconds(properties.getLeaseSeconds() + 1));
        assertThat(queue.stillEligible(first)).isFalse();
        var recovered = queue.claim().orElseThrow();
        assertThat(recovered.id()).isEqualTo(first.id());
        assertThat(recovered.claimId()).isNotEqualTo(first.claimId());
        assertThat(recovered.message().eventId()).isEqualTo(first.message().eventId());
        queue.complete(first, PushSender.Result.accepted());
        assertThat(onlyDelivery().getState()).isEqualTo(SENDING);
        queue.complete(recovered, PushSender.Result.accepted());
        assertThat(onlyDelivery().getState()).isEqualTo(ACCEPTED);
    }

    @Test
    void delayedWorkerLeavesAValidNotificationForTheNextLease() {
        register(peerSession, "receiver-device");
        send(room(), "발송 작업 지연");
        String eventId = notifications.findAll().getFirst().getEventId();
        delayAfterFirstClaim(Duration.ofSeconds(properties.getLeaseSeconds()));

        assertThat(dispatcher.dispatchOne()).isTrue();
        verifyNoInteractions(sender);
        assertThat(onlyDelivery().getState()).isEqualTo(SENDING);
        assertThat(dispatcher.dispatchOne()).isTrue();
        verify(sender).send(argThat(message -> eventId.equals(message.eventId())), eq("receiver-device"));
        assertThat(onlyDelivery().getState()).isEqualTo(ACCEPTED);
        assertThat(dispatcher.dispatchOne()).isFalse();
    }

    @Test
    void notificationExpiringAfterClaimIsRecordedAsExpiredWithoutSending() {
        register(peerSession, "receiver-device");
        send(room(), "알림 기한 도달");
        delayAfterFirstClaim(Duration.ofSeconds(properties.getTtlSeconds()));

        assertThat(dispatcher.dispatchOne()).isTrue();
        assertThat(onlyDelivery().getState()).isEqualTo(EXPIRED);
        assertThat(dispatcher.dispatchOne()).isFalse();
        verifyNoInteractions(sender);
    }

    private void delayAfterFirstClaim(Duration delay) {
        doAnswer(call -> {
            var work = call.callRealMethod();
            clock.advance(delay);
            return work;
        }).doCallRealMethod().when(queue).claim();
    }

    @Test
    void unregisteredResponseOnlyClearsTheExactBindingThatWasSent() {
        UUID installation = register(peerSession, "old-device-token");
        Long room = room();
        send(room, "토큰 갱신 전");
        var old = queue.claim().orElseThrow();
        registrations.register(
                peerSession, installation, new Register(Platform.IOS, "new-device-token"));
        var invalid =
                new PushSender.Result(
                        PushSender.Outcome.UNREGISTERED, "UNREGISTERED", Duration.ZERO);
        queue.complete(old, invalid);
        assertThat(device(installation).getToken()).isEqualTo("new-device-token");

        send(room, "새 토큰으로 발송");
        when(sender.send(any(), eq("new-device-token"))).thenReturn(invalid);
        assertThat(dispatcher.dispatchOne()).isTrue();
        assertThat(device(installation).getToken()).isNull();
        assertThat(device(installation).getTokenHash()).isNull();
        assertThat(registrations.devices(peer.getId()).getFirst().registered()).isFalse();
        assertThat(deliveries.findAll())
                .extracting(PushDelivery::getLastError)
                .containsOnly("UNREGISTERED");
    }

    @Test
    void expiresQueuedNotificationsAndDoesNotSendWhileDisabled() {
        register(peerSession, "receiver-device");
        send(room(), "오래된 알림");
        properties.setEnabled(false);
        assertThat(registrations.devices(peer.getId()).getFirst().dispatchEnabled()).isFalse();
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(onlyDelivery().getState()).isEqualTo(PENDING);
        properties.setEnabled(true);
        clock.advance(Duration.ofSeconds(properties.getTtlSeconds() + 1));
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(onlyDelivery().getState()).isEqualTo(EXPIRED);
        verifyNoInteractions(sender);
    }

    @Test
    void errandConfirmationQueuesTheResultOnceAfterPointSettlement() {
        register(ownerSession, "owner-device");
        register(peerSession, "peer-device");
        Long id = createErrand();
        var application = new ApplicationRequest(UUID.randomUUID(), "신청");
        Long applicationId = workflow.apply(id, peer.getId(), application).id();
        assertThat(workflow.apply(id, peer.getId(), application).id()).isEqualTo(applicationId);
        assertThat(dispatcher.dispatchOne()).isTrue();
        workflow.select(id, applicationId, owner.getId());
        workflow.select(id, applicationId, owner.getId());
        assertThat(dispatcher.dispatchOne()).isTrue();
        var pending =
                workflow.requestCompletion(
                        id, peer.getId(), new ActionRequest(UUID.randomUUID(), "완료"));
        assertThat(dispatcher.dispatchOne()).isTrue();
        var response = new RespondRequest(ResponseDecision.AGREE, "확인");
        workflow.respond(id, pending.currentAction().id(), owner.getId(), response);
        workflow.respond(id, pending.currentAction().id(), owner.getId(), response);
        assertThat(points.balance(peer.getId())).isEqualTo(1000);
        assertThat(dispatcher.dispatchOne()).isTrue();
        assertThat(dispatcher.dispatchOne()).isFalse();
        assertThat(notifications.findAll())
                .extracting(Notification::getKind)
                .containsExactlyInAnyOrder(
                        ERRAND_APPLICATION,
                        ERRAND_SELECTED,
                        ERRAND_COMPLETION_REQUESTED,
                        ERRAND_COMPLETED);
        verify(sender)
                .send(
                        argThat(
                                message ->
                                        message.kind() == ERRAND_COMPLETED
                                                && message.contextId().equals(id)),
                        eq("peer-device"));
    }

    @Test
    void deadlineReviewIsCommittedAndNotifiesBothPartiesEvenWhenConfirmationReturnsConflict() {
        register(ownerSession, "owner-device");
        register(peerSession, "peer-device");
        Long id = createErrand();
        var application =
                workflow.apply(id, peer.getId(), new ApplicationRequest(UUID.randomUUID(), "신청"));
        workflow.select(id, application.id(), owner.getId());
        var pending =
                workflow.requestCompletion(
                        id, peer.getId(), new ActionRequest(UUID.randomUUID(), "완료"));
        clock.advance(Duration.ofHours(48));
        assertThatThrownBy(
                        () ->
                                workflow.respond(
                                        id,
                                        pending.currentAction().id(),
                                        owner.getId(),
                                        new RespondRequest(ResponseDecision.AGREE, "기한 만료")))
                .isInstanceOf(ErrandReviewRequiredException.class);
        assertThat(points.balance(peer.getId())).isZero();
        assertThat(
                        notifications.findAll().stream()
                                .filter(event -> event.getKind() == ERRAND_REVIEW_REQUIRED)
                                .map(Notification::getRecipientId))
                .containsExactlyInAnyOrder(owner.getId(), peer.getId());
        assertThat(dispatcher.dispatchOne()).isTrue();
        assertThat(dispatcher.dispatchOne()).isTrue();
        assertThat(dispatcher.dispatchOne()).isFalse();
        verify(sender, times(2))
                .send(argThat(message -> message.kind() == ERRAND_REVIEW_REQUIRED), anyString());
    }

    @Test
    void openApiShowsAuthenticatedDeviceRegistrationAndSettings() throws Exception {
        var result =
                mvc.perform(get("/v3/api-docs/haazy")
                                .header("Authorization", ApiDocumentationAuth.adminBearer(users, jwt)))
                        .andExpect(status().isOk())
                        .andExpect(
                                jsonPath(
                                                "$.paths['/api/push/devices/{installationId}'].put.security[0].bearerAuth")
                                        .exists())
                        .andExpect(
                                jsonPath(
                                                "$.paths['/api/push/devices/{installationId}'].delete.responses['204']")
                                        .exists())
                        .andExpect(
                                jsonPath("$.paths['/api/users/me/notification-settings'].patch")
                                        .exists())
                        .andExpect(
                                jsonPath(
                                                "$.components.schemas.PushDeviceRegistration.properties.token")
                                        .exists())
                        .andExpect(
                                jsonPath("$.components.schemas.PushDevice.properties.token")
                                        .doesNotExist())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Path artifact = Path.of("build/api-docs/haazy-mobile-push.json");
        Files.createDirectories(artifact.getParent());
        Files.writeString(artifact, result);
    }

    private User user(String nickname) {
        return users.saveAndFlush(
                User.builder()
                        .email(UUID.randomUUID() + "@example.com")
                        .name(nickname)
                        .nickname(nickname)
                        .password("unused")
                        .grade(UserGrade.BRONZE)
                        .build());
    }

    private JwtPrincipal session(User user) {
        var session =
                sessions.saveAndFlush(
                        new RefreshSession(
                                user,
                                UUID.randomUUID().toString(),
                                clock.instant().plus(Duration.ofDays(30))));
        return new JwtPrincipal(
                user.getId(), user.getEmail(), user.getGrade().name(), session.getId());
    }

    private String auth(User user, JwtPrincipal session) {
        return "Bearer " + jwt.createAccessToken(user, session.sessionId());
    }

    private UUID register(JwtPrincipal session, String token) {
        UUID installation = UUID.randomUUID();
        registrations.register(session, installation, new Register(Platform.IOS, token));
        return installation;
    }

    private PushDevice device(UUID id) {
        return devices.findByInstallationId(id.toString()).orElseThrow();
    }

    private PushDelivery onlyDelivery() {
        var queued = deliveries.findAll();
        assertThat(queued).hasSize(1);
        return queued.getFirst();
    }

    private Long room() {
        return rooms.direct(owner.getId(), peer.getId()).id();
    }

    private ChatMessageResponseDto send(Long room, String content) {
        return chat.sendMessage(
                room, owner.getId(), new ChatMessageRequestDto(null, content, UUID.randomUUID()));
    }

    private Long createErrand() {
        points.saveAndFlush(new PointTransaction(owner, 5000, "테스트 초기 원장", LocalDateTime.now()));
        var request = new ErrandDto();
        ReflectionTestUtils.setField(request, "categoryId", 1L);
        ReflectionTestUtils.setField(request, "title", "심부름");
        ReflectionTestUtils.setField(request, "price", 1000);
        return errands.createErrand(owner.getId(), request);
    }
}
