package com.haazy.org.backend.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.chat.dto.ChatRoomDto.CreateByIdsRequest;
import com.haazy.org.backend.chat.service.ChatInvitationService;
import com.haazy.org.backend.chat.service.ChatRoomService;
import com.haazy.org.backend.notice.entity.Notice;
import com.haazy.org.backend.notice.repository.NoticeRepository;
import com.haazy.org.backend.notification.entity.Notification.InvitationStatus;
import com.haazy.org.backend.notification.service.NotificationInbox;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:chat-inbox;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class ChatInvitationInboxIntegrationTest {
    private static final String INBOX = "/api/users/me/notifications";
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ChatRoomService rooms;
    @Autowired ChatInvitationService invites;
    @Autowired NotificationInbox inbox;
    @Autowired NoticeRepository notices;
    @Autowired JwtProvider jwt;
    @Autowired Clock clock;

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
        var invitation = invites.invite(room.id(), owner.getId(), accepted.getId());
        assertThat(invites.invite(room.id(), owner.getId(), accepted.getId()).id()).isEqualTo(invitation.id());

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

        var other = invites.invite(room.id(), owner.getId(), declined.getId());
        invites.decide(other.id(), declined.getId(), InvitationStatus.DECLINED);
        mvc.perform(auth(get("/api/chat/rooms/" + room.id()), declined)).andExpect(status().isForbidden());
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

    private User user(String nickname) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .name("비공개 이름").nickname(nickname).grade(UserGrade.BRONZE).password("unused").build());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request, User user) {
        return request.header("Authorization", "Bearer " + jwt.createAccessToken(user));
    }
}
