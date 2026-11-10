package com.haazy.org.backend.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChatRoomServiceTest {

    @Mock
    private ChatRoomRepository rooms;
    @Mock
    private UserRepository users;

    private ChatRoomService service;

    @BeforeEach
    void setUp() {
        service = new ChatRoomService(rooms, users);
    }

    @Test
    void roomWithoutAnyOtherParticipantIsRejected() {
        assertThatThrownBy(() -> service.createRoom(new ChatRoomDto.CreateRequest("혼자", Set.of()), "a@x.com"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> service.createRoom(new ChatRoomDto.CreateRequest("혼자", null), "a@x.com"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.createRoom(new ChatRoomDto.CreateRequest("혼자", Set.of("A@x.com ")), "a@x.com"))
                .isInstanceOf(BusinessException.class);
        verify(rooms, never()).save(any());
    }

    @Test
    void nonexistentParticipantIsRejected() {
        when(users.findAllByEmailInForUpdate(any())).thenReturn(List.of(user("a@x.com")));
        when(users.findExistingEmails(any())).thenReturn(List.of("b@x.com"));

        assertThatThrownBy(() -> service.createRoom(new ChatRoomDto.CreateRequest("유령", Set.of("ghost@x.com")), "a@x.com"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.createRoom(
                new ChatRoomDto.CreateRequest("유령그룹", Set.of("b@x.com", "ghost@x.com")), "a@x.com"))
                .isInstanceOf(BusinessException.class);
        verify(rooms, never()).save(any());
    }

    @Test
    void participantEmailsAreNormalizedBeforeLookupAndStorage() {
        when(users.findAllByEmailInForUpdate(any())).thenReturn(List.of(user("a@x.com"), user("b@x.com")));
        when(rooms.findDirectRoom("a@x.com", "b@x.com")).thenReturn(Optional.empty());
        when(rooms.save(any(ChatRoom.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.createRoom(new ChatRoomDto.CreateRequest(" 둘만의 방 ", Set.of(" B@X.com ")), "a@x.com");

        ArgumentCaptor<ChatRoom> saved = ArgumentCaptor.forClass(ChatRoom.class);
        verify(rooms).save(saved.capture());
        assertThat(saved.getValue().getParticipants()).containsExactlyInAnyOrder("a@x.com", "b@x.com");
        assertThat(saved.getValue().getName()).isEqualTo("둘만의 방");
        assertThat(saved.getValue().getCreatorEmail()).isEqualTo("a@x.com");
    }

    @Test
    void roomNamesWithScriptsOrControlCharactersAreRejected() {
        for (String name : List.of("<script>alert(1)</script>", "a\u0000b", "line\nbreak", "rtl‮override", "   ")) {
            assertThatThrownBy(() -> service.createRoom(new ChatRoomDto.CreateRequest(name, Set.of("b@x.com")), "a@x.com"))
                    .isInstanceOf(BusinessException.class);
        }
        verify(rooms, never()).save(any());
    }

    @Test
    void emojiRoomNamesStillWork() {
        assertThat(ChatRoomDto.NAME_PATTERN.matcher("👨‍👩‍👧 가족방 ❤️").matches()).isTrue();
        assertThat(ChatRoomDto.NAME_PATTERN.matcher("<b>x</b>").matches()).isFalse();
    }

    @Test
    void creatorCanInviteIntoADirectRoomAndItBecomesAGroup() {
        ChatRoom direct = room("a@x.com", "a@x.com", "b@x.com");
        when(rooms.findByIdForUpdate(1L)).thenReturn(Optional.of(direct));
        when(users.existsByEmail("c@x.com")).thenReturn(true);

        service.addParticipant(1L, " C@x.com ", "a@x.com");

        assertThat(direct.getParticipants()).containsExactlyInAnyOrder("a@x.com", "b@x.com", "c@x.com");
        assertThat(direct.getHistoryCutoffs()).containsKey("c@x.com");
    }

    @Test
    void nonCreatorCannotInviteIntoARoomThatHasACreator() {
        ChatRoom group = room("a@x.com", "a@x.com", "b@x.com", "c@x.com");
        when(rooms.findByIdForUpdate(1L)).thenReturn(Optional.of(group));

        assertThatThrownBy(() -> service.addParticipant(1L, "d@x.com", "b@x.com"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void anyParticipantCanInviteIntoALegacyRoomAndBecomesItsCreator() {
        ChatRoom legacy = room(null, "a@x.com", "b@x.com", "c@x.com");
        when(rooms.findByIdForUpdate(1L)).thenReturn(Optional.of(legacy));
        when(users.existsByEmail("d@x.com")).thenReturn(true);

        service.addParticipant(1L, "d@x.com", "b@x.com");

        assertThat(legacy.getParticipants()).contains("d@x.com");
        assertThat(legacy.getCreatorEmail()).isEqualTo("b@x.com");
    }

    @Test
    void outsiderCannotInviteIntoALegacyRoom() {
        ChatRoom legacy = room(null, "a@x.com", "b@x.com");
        when(rooms.findByIdForUpdate(1L)).thenReturn(Optional.of(legacy));

        assertThatThrownBy(() -> service.addParticipant(1L, "d@x.com", "eve@x.com"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThat(legacy.getCreatorEmail()).isNull();
    }

    @Test
    void directRoomCreationLocksBothUsersBeforeLookingForAnExistingRoom() {
        when(users.findAllByEmailInForUpdate(any())).thenReturn(List.of(user("a@x.com"), user("b@x.com")));
        ChatRoom existing = room("a@x.com", "a@x.com", "b@x.com");
        when(rooms.findDirectRoom("a@x.com", "b@x.com")).thenReturn(Optional.of(existing));

        service.createRoom(new ChatRoomDto.CreateRequest("dm", Set.of("b@x.com")), "a@x.com");

        var order = org.mockito.Mockito.inOrder(users, rooms);
        order.verify(users).findAllByEmailInForUpdate(any());
        order.verify(rooms).findDirectRoom("a@x.com", "b@x.com");
        verify(rooms, never()).save(any());
    }

    private static com.haazy.org.backend.user.entity.User user(String email) {
        var user = org.mockito.Mockito.mock(com.haazy.org.backend.user.entity.User.class);
        when(user.getEmail()).thenReturn(email);
        return user;
    }

    private static ChatRoom room(String creator, String... participants) {
        return ChatRoom.builder().name("room").participants(new HashSet<>(Set.of(participants)))
                .creatorEmail(creator).createdAt(LocalDateTime.now()).build();
    }
}
