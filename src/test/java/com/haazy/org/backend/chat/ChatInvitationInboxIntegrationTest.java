package com.haazy.org.backend.chat;

import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.dto.ChatRoomDto.CreateByIdsRequest;
import com.haazy.org.backend.chat.service.ChatAccess;
import com.haazy.org.backend.chat.service.ChatInvitationService;
import com.haazy.org.backend.chat.service.ChatMessageService;
import com.haazy.org.backend.chat.service.ChatRoomService;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.notice.entity.Notice;
import com.haazy.org.backend.notice.repository.NoticeRepository;
import com.haazy.org.backend.notification.entity.Notification;
import com.haazy.org.backend.notification.entity.Notification.InvitationStatus;
import com.haazy.org.backend.notification.entity.PushTypes.Kind;
import com.haazy.org.backend.notification.repository.NotificationRepository;
import com.haazy.org.backend.notification.service.NotificationInbox;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.dto.WithdrawalDto.ConfirmRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.WithdrawalService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
        // H2 compares its TIMESTAMP WITH TIME ZONE to JDBC wall times in the session zone.
        // Match the UTC DATETIME values used by the MariaDB inbox, independent of JVM timezone.
        "spring.datasource.url=jdbc:h2:mem:chat-inbox;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000;TIME ZONE=UTC",
        "spring.datasource.hikari.transaction-isolation=TRANSACTION_REPEATABLE_READ"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@AutoConfigureMockMvc
class ChatInvitationInboxIntegrationTest {
    private static final String INBOX = "/api/users/me/notifications";
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ChatRoomService rooms;
    @Autowired ChatInvitationService invites;
    @Autowired NotificationInbox inbox;
    @Autowired NotificationRepository notifications;
    @Autowired WithdrawalService withdrawals;
    @Autowired NoticeRepository notices;
    @Autowired JwtProvider jwt;
    @Autowired ChatService chat;
    @Autowired ChatMessageService history;
    @MockitoSpyBean ChatAccess access;
    @MockitoSpyBean Clock clock;

    @DynamicPropertySource
    static void useCiDatabase(DynamicPropertyRegistry registry) {
        var url = System.getenv("CHAT_INBOX_TEST_DB_URL");
        if (url == null) return;
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.driver-class-name", () -> System.getenv("SECURITY_TEST_DB_DRIVER"));
        registry.add("spring.datasource.username", () -> System.getenv("SECURITY_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("SECURITY_TEST_DB_PASSWORD"));
        registry.add("spring.jpa.properties.hibernate.dialect", () -> System.getenv("SECURITY_TEST_DB_DIALECT"));
    }

    @BeforeEach
    void clearNotices() {
        notices.deleteAllInBatch();
    }

    @Test
    void firstPageLimitsVisibleRowsPerSourceAndKeepsTheGlobalTieBreakers() throws Exception {
        var member = user("목록 회원");
        var time = Instant.parse("2026-12-01T01:02:03Z");
        var event = event(member, Kind.CHAT_MESSAGE, time);
        var second = event(member, Kind.CHAT_MESSAGE, time);
        var notice = notices.saveAndFlush(new Notice(member.getId(), "공지", "내용", time));
        for (int i = 0; i < 4; i++) {
            event(member, Kind.CHAT_INVITATION, time.plusSeconds(i + 1));
        }
        mvc.perform(auth(get(INBOX).param("size", "2"), member))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].source").value("NOTICE"))
                .andExpect(jsonPath("$.content[0].id").value(notice.getId()))
                .andExpect(jsonPath("$.content[1].id").value(second.getId()))
                .andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(auth(get(INBOX).param("page", "1").param("size", "2"), member))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(event.getId()))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    private Notification event(User recipient, Kind kind, Instant time) {
        return notifications.saveAndFlush(new Notification(UUID.randomUUID().toString(), recipient.getId(),
                null, kind, Long.MAX_VALUE, null, null, time, time.plus(Duration.ofDays(7))));
    }

    @Test
    void searchReturnsPublicNamesAndOnlyTheRecipientCanAcceptOrDecline() throws Exception {
        var owner = user("초대자");
        var member = user("기존회원");
        var peer = user("기존회원2");
        var accepted = user("바다검색회원");
        var declined = user("거절회원");

        mvc.perform(auth(get("/api/chat/rooms/candidates").param("name", "바다검색"), owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(accepted.getId()))
                .andExpect(jsonPath("$[0].nickname").value("바다검색회원"))
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].name").doesNotExist());

        var room = rooms.createRoomByIds(new CreateByIdsRequest("과제 그룹", Set.of(member.getId(), peer.getId())), owner.getId());
        var pending = "/api/chat/rooms/" + room.id() + "/invitations";
        mvc.perform(auth(get("/api/chat/rooms/" + room.id()), member))
                .andExpect(jsonPath("$.canInvite").value(true));
        mvc.perform(auth(post(pending), declined).contentType("application/json")
                        .content("{\"recipientId\":" + accepted.getId() + "}"))
                .andExpect(status().isForbidden());
        mvc.perform(auth(post(pending), member).contentType("application/json")
                        .content("{\"recipientId\":" + accepted.getId() + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        var invitation = invites.invite(room.id(), member.getId(), accepted.getId());
        assertThat(invites.invite(room.id(), owner.getId(), accepted.getId()).id()).isEqualTo(invitation.id());
        mvc.perform(auth(get(pending), member)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(accepted.getId()))
                .andExpect(jsonPath("$[0].email").doesNotExist());
        mvc.perform(auth(get(pending), accepted)).andExpect(status().isForbidden());

        mvc.perform(auth(get("/api/chat/rooms/" + room.id()), accepted)).andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/chat/invitations/" + invitation.id()), declined)).andExpect(status().isNotFound());
        mvc.perform(auth(get("/api/chat/invitations/" + invitation.id()), accepted))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(3))
                .andExpect(jsonPath("$.members[0].email").doesNotExist());

        mvc.perform(auth(get(INBOX), accepted))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].type").value("CHAT_INVITATION"))
                .andExpect(jsonPath("$.content[0].invitationStatus").value("PENDING"))
                .andExpect(jsonPath("$.newUntil").exists());
        mvc.perform(auth(put(INBOX + "/EVENT/" + invitation.id() + "/read"), declined)).andExpect(status().isNoContent());
        assertThat(inbox.page(accepted.getId(), 0, 20).content().getFirst().readAt()).isNull();

        assertThat(invites.decide(invitation.id(), accepted.getId(), InvitationStatus.ACCEPTED).roomId()).isEqualTo(room.id());
        assertThat(invites.decide(invitation.id(), accepted.getId(), InvitationStatus.ACCEPTED).status()).isEqualTo(InvitationStatus.ACCEPTED);
        assertThat(inbox.page(accepted.getId(), 0, 20).newUntil()).isNull();
        assertThat(rooms.getRoom(room.id(), accepted.getId()).participantIds()).contains(accepted.getId());
        mvc.perform(auth(get(pending), member)).andExpect(jsonPath("$.length()").value(0));

        var other = invites.invite(room.id(), owner.getId(), declined.getId());
        invites.decide(other.id(), declined.getId(), InvitationStatus.DECLINED);
        mvc.perform(auth(get("/api/chat/rooms/" + room.id()), declined)).andExpect(status().isForbidden());
        mvc.perform(auth(get(pending), owner)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(auth(delete("/api/chat/rooms/" + room.id() + "/participants/me"), accepted))
                .andExpect(status().isNoContent());
        mvc.perform(auth(get("/api/chat/invitations/" + invitation.id()), accepted))
                .andExpect(status().isForbidden());
    }

    @Test
    void leavingOnlyRemovesTheCallerAndOldInvitesAreNoLongerPending() throws Exception {
        var owner = user("방을 나가는 회원");
        var peer = user("그룹 참여자");
        var third = user("또 다른 참여자");
        var recipient = user("대기 중인 회원");
        var room = rooms.createRoomByIds(new CreateByIdsRequest("그룹", Set.of(peer.getId(), third.getId())), owner.getId());
        var invite = invites.invite(room.id(), owner.getId(), recipient.getId());
        var path = "/api/chat/rooms/" + room.id();
        mvc.perform(auth(delete(path + "/participants/me"), owner)).andExpect(status().isNoContent());
        mvc.perform(auth(delete(path + "/participants/me"), owner)).andExpect(status().isNoContent());
        mvc.perform(auth(get(path), owner)).andExpect(status().isForbidden());
        assertThat(rooms.getMyRooms(owner.getId())).isEmpty();
        assertThat(rooms.getRoom(room.id(), peer.getId()).participantIds()).containsExactlyInAnyOrder(peer.getId(), third.getId());
        assertThat(rooms.getRoom(room.id(), peer.getId()).canInvite()).isTrue();
        assertThat(invites.pending(room.id(), peer.getId())).isEmpty();
        assertThat(inbox.page(recipient.getId(), 0, 20).content()).isEmpty();
        mvc.perform(auth(get("/api/chat/invitations/" + invite.id()), recipient)).andExpect(status().isNotFound());
    }

    @Test
    void expirationEndsPendingOnBothSidesAndAllowsAFreshInvitation() throws Exception {
        var owner = user("초대자");
        var member = user("참여자");
        var recipient = user("초대 대상");
        var room = group(owner, member);
        var invite = invites.invite(room, owner.getId(), recipient.getId());
        var expiry = notifications.findById(invite.id()).orElseThrow().getExpiresAt();
        doReturn(expiry.minusNanos(1_000)).when(clock).instant();
        assertThat(invites.pending(room, member.getId())).hasSize(1);
        assertThat(invites.invite(room, member.getId(), recipient.getId()).id()).isEqualTo(invite.id());
        assertThat(inbox.page(recipient.getId(), 0, 20).content()).hasSize(1);
        assertThat(notifications.isPendingInvitation(invite.id(), clock.instant())).isTrue();

        doReturn(expiry).when(clock).instant();
        assertUnavailable(invite.id(), room, member, recipient);
        mvc.perform(auth(get("/api/chat/invitations/" + invite.id()), recipient))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHAT_INVITATION_NOT_FOUND"));
        var next = invites.invite(room, member.getId(), recipient.getId());
        assertThat(next.id()).isNotEqualTo(invite.id());
        assertThat(inbox.page(recipient.getId(), 0, 20).content())
                .extracting(NotificationInbox.Entry::id).containsExactly(next.id());
        assertThat(invites.decide(next.id(), recipient.getId(), InvitationStatus.ACCEPTED).status())
                .isEqualTo(InvitationStatus.ACCEPTED);
    }

    @Test
    void invitationExpiringDuringTheRoomLockIsNotAccepted() {
        var sender = user("초대자");
        var member = user("참여자");
        var recipient = user("초대 대상");
        var room = group(sender, member);
        var invitation = invites.invite(room, sender.getId(), recipient.getId());
        var expiry = notifications.findById(invitation.id()).orElseThrow().getExpiresAt();
        doReturn(expiry.minusSeconds(1)).when(clock).instant();
        doAnswer(call -> {
            var locked = call.callRealMethod();
            doReturn(expiry).when(clock).instant();
            return locked;
        }).when(access).locked(room);
        assertThatThrownBy(() -> invites.decide(invitation.id(), recipient.getId(), InvitationStatus.ACCEPTED))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CHAT_INVITATION_NOT_FOUND));
        assertThat(rooms.getRoom(room, member.getId()).participantIds()).doesNotContain(recipient.getId());
    }

    @Test
    void withdrawalPreservesHistoricalMembershipButDoesNotBlockANewInvitation() {
        var sender = user("초대자");
        var member = user("참여자");
        var recipient = user("초대 대상");
        var room = group(sender, member);
        var stale = invites.invite(room, sender.getId(), recipient.getId());
        withdraw(sender);
        assertThat(rooms.getRoom(room, member.getId()).participantIds()).contains(sender.getId());
        assertUnavailable(stale.id(), room, member, recipient);
        var replacement = invites.invite(room, member.getId(), recipient.getId());
        assertThat(replacement.id()).isNotEqualTo(stale.id());
        assertThat(invites.pending(room, member.getId())).hasSize(1);
        withdraw(recipient);
        assertThat(invites.pending(room, member.getId())).isEmpty();
        assertThat(notifications.isPendingInvitation(replacement.id(), clock.instant())).isFalse();
    }

    @Test
    void newChatEventsOnlyGoToActiveMembersWhileEarlierHistoryStaysIntact() throws Exception {
        var sender = user("발신자");
        var peer = user("참여자");
        var former = user("탈퇴 예정");
        var removed = user("삭제 예정");
        var room = rooms.createRoomByIds(new CreateByIdsRequest("그룹",
                Set.of(peer.getId(), former.getId(), removed.getId())), sender.getId());
        var first = chat.sendMessage(room.id(), sender.getId(), new ChatMessageRequestDto(null, "첫 소식"));
        var oldKey = "chat:message:" + first.id();
        assertThat(notifications.findByEventKeyAndRecipientId(oldKey, former.getId())).isPresent();

        withdraw(former);
        mvc.perform(delete("/auth/admin/users/{email}", removed.getEmail())
                        .header("Authorization", adminBearer(users, jwt)))
                .andExpect(status().isNoContent());
        mvc.perform(auth(post("/api/chat/rooms/{id}/messages", room.id()), sender)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":"새 소식","requestId":"%s"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isOk());

        var updated = rooms.getRoom(room.id(), peer.getId());
        assertThat(updated.participantIds()).isEqualTo(room.participantIds());
        assertThat(updated.lastMessage().content()).isEqualTo("새 소식");
        var newKey = "chat:message:" + updated.lastMessageId();
        assertThat(notifications.findByEventKeyAndRecipientId(newKey, peer.getId())).isPresent();
        assertThat(notifications.findByEventKeyAndRecipientId(newKey, sender.getId())).isEmpty();
        assertThat(List.of(former.getId(), removed.getId())).allSatisfy(id ->
                assertThat(notifications.findByEventKeyAndRecipientId(newKey, id)).isEmpty());
        assertThat(notifications.findByEventKeyAndRecipientId(oldKey, former.getId())).isPresent();
        mvc.perform(auth(get(INBOX), peer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].targetId").value(room.id()));
    }

    @Test
    void completedDecisionsKeepTheirPreviewsAndReceiptsAfterExpiry() {
        var owner = user("초대자");
        var room = group(owner, user("참여자"));
        var accepted = user("수락자");
        var declined = user("거절자");
        var first = invites.invite(room, owner.getId(), accepted.getId());
        var second = invites.invite(room, owner.getId(), declined.getId());
        var accept = invites.decide(first.id(), accepted.getId(), InvitationStatus.ACCEPTED);
        var decline = invites.decide(second.id(), declined.getId(), InvitationStatus.DECLINED);
        var expiry = notifications.findById(second.id()).orElseThrow().getExpiresAt();
        doReturn(expiry.plusSeconds(1)).when(clock).instant();
        assertThat(invites.preview(first.id(), accepted.getId()).members()).hasSize(4);
        assertThat(invites.preview(second.id(), declined.getId()).members()).isEmpty();
        assertThat(invites.decide(first.id(), accepted.getId(), InvitationStatus.ACCEPTED)).isEqualTo(accept);
        assertThat(invites.decide(second.id(), declined.getId(), InvitationStatus.DECLINED)).isEqualTo(decline);
        assertThat(inbox.page(accepted.getId(), 0, 20).content().getFirst().invitationStatus())
                .isEqualTo(InvitationStatus.ACCEPTED);
        assertThat(inbox.page(declined.getId(), 0, 20).content().getFirst().invitationStatus())
                .isEqualTo(InvitationStatus.DECLINED);
    }

    private Long group(User owner, User member) {
        return rooms.createRoomByIds(new CreateByIdsRequest("그룹", Set.of(member.getId(), user("동료").getId())),
                owner.getId()).id();
    }

    private void withdraw(User member) {
        var principal = new JwtPrincipal(member.getId(), member.getEmail(), member.getGrade().name());
        withdrawals.confirm(principal, new ConfirmRequest(true, withdrawals.preview(principal).confirmationToken()));
    }

    private void assertUnavailable(Long id, Long room, User member, User recipient) {
        assertThat(invites.pending(room, member.getId())).isEmpty();
        assertThat(notifications.isPendingInvitation(id, clock.instant())).isFalse();
        var page = inbox.page(recipient.getId(), 0, 20);
        assertThat(page.content()).isEmpty();
        assertThat(page.newUntil()).isNull();
        assertThatThrownBy(() -> invites.preview(id, recipient.getId()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CHAT_INVITATION_NOT_FOUND));
        assertThatThrownBy(() -> invites.decide(id, recipient.getId(), InvitationStatus.ACCEPTED))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CHAT_INVITATION_NOT_FOUND));
        assertThat(rooms.getRoom(room, member.getId()).participantIds()).doesNotContain(recipient.getId());
    }

    @Test
    void reopeningDirectChatRestoresOnlyTheCallerWithAFreshHistoryCutoff() {
        var owner = user("1대1 방을 나가는 회원");
        var peer = user("1대1 상대");
        var room = rooms.direct(owner.getId(), peer.getId());
        rooms.leave(room.id(), owner.getId());
        assertThat(rooms.direct(peer.getId(), owner.getId()).participantIds()).containsExactly(peer.getId());
        var reopened = rooms.direct(owner.getId(), peer.getId());
        assertThat(reopened.canInvite()).isFalse();
        assertThat(reopened.id()).isEqualTo(room.id());
        assertThat(reopened.participantIds()).containsExactlyInAnyOrder(owner.getId(), peer.getId());
    }

    @Test
    void legacyPushSettingsLeaveTheSeparateNoticeChoiceIntact() throws Exception {
        var member = user("공지 설정");
        var notice = notices.saveAndFlush(new Notice(member.getId(), "안내", "공지 내용", clock.instant()));
        var settings = "/api/users/me/notification-settings";

        mvc.perform(auth(patch(settings), member).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pushEnabled\":false,\"chatEnabled\":true,\"errandEnabled\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.noticeEnabled").value(true));
        assertThat(inbox.page(member.getId(), 0, 20).content()).singleElement()
                .satisfies(row -> assertThat(row.id()).isEqualTo(notice.getId()));

        mvc.perform(auth(patch(settings), member).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"noticeEnabled\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pushEnabled").value(false));
        mvc.perform(auth(patch(settings), member).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pushEnabled\":true,\"chatEnabled\":true,\"errandEnabled\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.noticeEnabled").value(false));
        assertThat(inbox.page(member.getId(), 0, 20).content()).isEmpty();
    }

    @Test
    void oldUnreadNoticeDoesNotSetBadgeAndSettingsHideNoticesPerAccount() throws Exception {
        var member = user("공지 수신자");
        var other = user("다른 공지 수신자");
        var notice = notices.saveAndFlush(new Notice(other.getId(), "예전 공지", "내용",
                clock.instant().minus(Duration.ofHours(25))));
        var old = inbox.page(member.getId(), 0, 20);
        assertThat(old.content()).anyMatch(row -> row.id().equals(notice.getId()) && row.readAt() == null);
        assertThat(old.newUntil()).isNull();

        mvc.perform(auth(put(INBOX + "/NOTICE/" + notice.getId() + "/read"), member)).andExpect(status().isNoContent());
        var seen = inbox.page(member.getId(), 0, 20).content().getFirst();
        assertThat(seen.readAt()).isNotNull();
        assertThat(inbox.page(other.getId(), 0, 20).content().getFirst().readAt()).isNull();
        mvc.perform(auth(patch("/api/users/me/notification-settings"), member)
                .contentType(MediaType.APPLICATION_JSON).content("{\"noticeEnabled\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.noticeEnabled").value(false));
        assertThat(inbox.page(member.getId(), 0, 20).content()).isEmpty();
    }

    @Test
    void inviteAcceptanceUsesTheLastMessageCommittedBeforeObtainingTheRoomLock() throws Exception {
        var owner = user("초대자");
        var sender = user("기존 발신자");
        var peer = user("기존 참여자");
        var recipient = user("새 참여자");
        var room = rooms.createRoomByIds(new CreateByIdsRequest("참여 이력", Set.of(sender.getId(), peer.getId())), owner.getId());
        var invite = invites.invite(room.id(), owner.getId(), recipient.getId());
        var atRoomLock = new CountDownLatch(1);
        var sentBeforeAcceptance = new CountDownLatch(1);
        var acceptingThread = new AtomicReference<Thread>();
        doAnswer(call -> {
            if (Thread.currentThread() == acceptingThread.get()) {
                atRoomLock.countDown();
                assertThat(sentBeforeAcceptance.await(10, TimeUnit.SECONDS)).isTrue();
            }
            return call.callRealMethod();
        }).when(access).locked(room.id());

        ChatMessageResponseDto beforeJoin;
        try (var executor = Executors.newSingleThreadExecutor()) {
            var acceptance = executor.submit(() -> {
                acceptingThread.set(Thread.currentThread());
                return invites.decide(invite.id(), recipient.getId(), InvitationStatus.ACCEPTED);
            });
            try {
                assertThat(atRoomLock.await(10, TimeUnit.SECONDS)).isTrue();
                beforeJoin = chat.sendMessage(room.id(), sender.getId(),
                        new ChatMessageRequestDto(null, "참여 전 전송"));
            } finally {
                sentBeforeAcceptance.countDown();
            }
            assertThat(acceptance.get(10, TimeUnit.SECONDS).status()).isEqualTo(InvitationStatus.ACCEPTED);
        }

        var afterJoin = chat.sendMessage(room.id(), sender.getId(),
                new ChatMessageRequestDto(null, "참여 후 전송"));
        assertThat(rooms.getRoom(room.id(), recipient.getId()).lastReadMessageId()).isEqualTo(beforeJoin.id());
        assertThat(history.sync(room.id(), recipient.getId(), 0, 20).content())
                .extracting(ChatMessageResponseDto::id).containsExactly(afterJoin.id());
        assertThat(history.getMessages(room.id(), recipient.getId(), null, null))
                .extracting(ChatMessageResponseDto::id).containsExactly(afterJoin.id());
        assertThatThrownBy(() -> history.lookup(room.id(), recipient.getId(), List.of(beforeJoin.id())))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CHAT_MESSAGE_NOT_FOUND));
    }

    @Test
    void badgeUsesTheLatestVisibleUnreadAcrossSourcesEvenOnAnEmptyPage() {
        var member = user("배지 회원");
        var now = Instant.parse("2026-12-01T12:00:00.123456Z");
        doReturn(now).when(clock).instant();
        var eventTime = now.minus(Duration.ofHours(1));
        var noticeTime = now.minus(Duration.ofHours(2));
        var newest = event(member, Kind.CHAT_MESSAGE, eventTime);
        var notice = notices.saveAndFlush(new Notice(member.getId(), "공지", "내용", noticeTime));
        event(member, Kind.CHAT_MESSAGE, now.minus(Duration.ofHours(24)));
        event(member, Kind.CHAT_INVITATION, now);
        event(user("다른 회원"), Kind.CHAT_MESSAGE, now);

        assertThat(inbox.page(member.getId(), 10, 2).newUntil()).isEqualTo(eventTime.plus(Duration.ofHours(24)));
        inbox.read(member.getId(), NotificationInbox.Source.EVENT, newest.getId());
        assertThat(inbox.page(member.getId(), 10, 2).newUntil()).isEqualTo(noticeTime.plus(Duration.ofHours(24)));
        inbox.read(member.getId(), NotificationInbox.Source.NOTICE, notice.getId());
        assertThat(inbox.page(member.getId(), 10, 2).newUntil()).isNull();
        doReturn(now.minusNanos(1_000)).when(clock).instant();
        assertThat(inbox.page(member.getId(), 10, 2).newUntil()).isEqualTo(now);
    }

    @Test
    void inboxTimestampsAreUtcAndBadgeExpiresExactlyAtTwentyFourHours() {
        var member = user("시간대 검증");
        var createdAt = Instant.parse("2026-12-01T01:02:03.123456Z");
        var readAt = createdAt.plus(Duration.ofHours(20));
        var expiresAt = createdAt.plus(Duration.ofHours(24));
        var notice = notices.saveAndFlush(new Notice(member.getId(), "시간대 공지", "내용", createdAt));
        doReturn(readAt).when(clock).instant();
        var current = inbox.page(member.getId(), 0, 20);
        assertThat(current.content().getFirst().createdAt()).isEqualTo(createdAt);
        assertThat(current.newUntil()).isEqualTo(expiresAt);

        doReturn(expiresAt.minusSeconds(1)).when(clock).instant();
        assertThat(inbox.page(member.getId(), 0, 20).newUntil()).isEqualTo(expiresAt);
        doReturn(expiresAt).when(clock).instant();
        assertThat(inbox.page(member.getId(), 0, 20).newUntil()).isNull();

        doReturn(readAt).when(clock).instant();
        inbox.read(member.getId(), NotificationInbox.Source.NOTICE, notice.getId());
        assertThat(inbox.page(member.getId(), 0, 20).content().getFirst().readAt()).isEqualTo(readAt);
        doReturn(expiresAt).when(clock).instant();
        inbox.read(member.getId(), NotificationInbox.Source.NOTICE, notice.getId());
        assertThat(inbox.page(member.getId(), 0, 20).content().getFirst().readAt()).isEqualTo(readAt);
    }

    private User user(String nickname) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .name("비공개 이름").nickname(nickname).grade(UserGrade.BRONZE).password("unused").build());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request, User user) {
        return request.header("Authorization", "Bearer " + jwt.createAccessToken(user));
    }
}
