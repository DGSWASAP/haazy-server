package com.haazy.org.backend.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class ChatHistoryAccessIntegrationTest {

    @Autowired ChatRoomService rooms;
    @Autowired ChatMessageService history;
    @Autowired ChatMessageRepository messages;
    @Autowired UserRepository users;

    @Test
    void onlyTheCreatorCanInviteAndTheInviteeCannotReadOldMessages() {
        String owner = newUser();
        String member = newUser();
        String other = newUser();
        String invitee = newUser();

        Long groupId = rooms.createRoom(new ChatRoomDto.CreateRequest("Group", Set.of(member, other)), owner).id();
        assertThatThrownBy(() -> rooms.addParticipant(groupId, invitee, member))
                .isInstanceOf(BusinessException.class);

        save(groupId, owner, "old", LocalDateTime.now().minusMinutes(1));
        rooms.addParticipant(groupId, invitee, owner);
        save(groupId, owner, "new", LocalDateTime.now().plusSeconds(1));

        assertThat(history.getMessages(groupId, invitee)).extracting(ChatMessageResponseDto::content)
                .containsExactly("new");
        assertThat(history.getMessages(groupId, member)).extracting(ChatMessageResponseDto::content)
                .containsExactly("old", "new");
    }

    @Test
    void aDirectRoomStaysPrivateAndANewGroupIsCreatedInstead() {
        String owner = newUser();
        String member = newUser();
        String invitee = newUser();

        Long directId = rooms.createRoom(new ChatRoomDto.CreateRequest("Direct", Set.of(member)), owner).id();
        assertThatThrownBy(() -> rooms.addParticipant(directId, invitee, owner))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CHAT_DIRECT_INVITE_NOT_ALLOWED));
        assertThat(rooms.getRoom(directId, owner).participants()).containsExactlyInAnyOrder(owner, member);

        Long groupId = rooms.createRoom(new ChatRoomDto.CreateRequest("Group", Set.of(member, invitee)), owner).id();
        assertThat(groupId).isNotEqualTo(directId);
        assertThat(rooms.createRoom(new ChatRoomDto.CreateRequest("Direct", Set.of(member)), owner).id())
                .isEqualTo(directId);
    }

    @Test
    void roomsCannotBeCreatedAloneOrWithNonexistentUsers() {
        String owner = newUser();

        assertThatThrownBy(() -> rooms.createRoom(new ChatRoomDto.CreateRequest("Solo", Set.of()), owner))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> rooms.createRoom(
                new ChatRoomDto.CreateRequest("Ghost", Set.of("ghost-" + UUID.randomUUID() + "@x.test")), owner))
                .isInstanceOf(BusinessException.class);
    }

    private String newUser() {
        return users.save(User.builder().email(UUID.randomUUID() + "@x.test")
                .password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build()).getEmail();
    }

    private void save(Long room, String sender, String content, LocalDateTime sentAt) {
        messages.save(ChatMessage.builder().chatRoomId(room).sender(sender).content(content).createdAt(sentAt).build());
    }
}
