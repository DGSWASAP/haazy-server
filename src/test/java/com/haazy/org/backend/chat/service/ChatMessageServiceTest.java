package com.haazy.org.backend.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.exception.BusinessException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChatMessageServiceTest {

    private final ChatRoomRepository rooms = mock(ChatRoomRepository.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);

    @Test
    void historyForAnInviteeExcludesMessagesSentAtOrBeforeTheInviteInstant() {
        LocalDateTime joinedAt = LocalDateTime.of(2026, 1, 1, 12, 0, 0, 123_456_000);
        ChatRoom room = ChatRoom.builder().name("g").participants(new HashSet<>(Set.of("a@x.com")))
                .creatorEmail("a@x.com").createdAt(LocalDateTime.now()).build();
        room.addParticipant("new@x.com", joinedAt);
        when(rooms.findById(1L)).thenReturn(Optional.of(room));
        when(messages.findByChatRoomIdAndCreatedAtGreaterThanOrderByIdDesc(eq(1L), eq(joinedAt), any()))
                .thenReturn(List.of());

        new ChatMessageService(rooms, messages).getMessages(1L, "new@x.com");

        // 초대와 같은 시각의 메시지는 초대 직전 메시지일 수 있으므로 엄격히 '>' 로 조회해야 한다.
        verify(messages).findByChatRoomIdAndCreatedAtGreaterThanOrderByIdDesc(eq(1L), eq(joinedAt), any());
        verify(messages, never()).findByChatRoomIdOrderByIdDesc(any(), any());
    }

    @Test
    void historyIsPagedNewestFirstFromTheDatabaseButReturnedOldestFirst() {
        ChatRoom room = ChatRoom.builder().name("g").participants(new HashSet<>(Set.of("a@x.com")))
                .creatorEmail("a@x.com").createdAt(LocalDateTime.now()).build();
        when(rooms.findById(1L)).thenReturn(Optional.of(room));
        ChatMessage newer = message(1L, 30L, "newer");
        ChatMessage older = message(1L, 20L, "older");
        when(messages.findByChatRoomIdAndIdLessThanOrderByIdDesc(eq(1L), eq(31L), any()))
                .thenReturn(List.of(newer, older));
        var captor = org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);

        var result = new ChatMessageService(rooms, messages).getMessages(1L, "a@x.com", 5000, 31L);

        verify(messages).findByChatRoomIdAndIdLessThanOrderByIdDesc(eq(1L), eq(31L), captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(ChatMessageService.MAX_LIMIT);
        assertThat(result).extracting(m -> m.content()).containsExactly("older", "newer");
    }

    @Test
    void historyWithoutParametersIsCappedAtTheDefaultLimit() {
        ChatRoom room = ChatRoom.builder().name("g").participants(new HashSet<>(Set.of("a@x.com")))
                .creatorEmail("a@x.com").createdAt(LocalDateTime.now()).build();
        when(rooms.findById(1L)).thenReturn(Optional.of(room));
        when(messages.findByChatRoomIdOrderByIdDesc(eq(1L), any())).thenReturn(List.of());
        var captor = org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);

        new ChatMessageService(rooms, messages).getMessages(1L, "a@x.com");

        verify(messages).findByChatRoomIdOrderByIdDesc(eq(1L), captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(ChatMessageService.DEFAULT_LIMIT);
    }

    private static ChatMessage message(Long room, Long id, String content) {
        ChatMessage message = ChatMessage.builder().chatRoomId(room).sender("a@x.com").content(content)
                .createdAt(LocalDateTime.now()).build();
        org.springframework.test.util.ReflectionTestUtils.setField(message, "id", id);
        return message;
    }

    @Test
    void sendMessageRejectsBlankAndOverlongContentAndStripsControlCharacters() {
        ChatService chat = new ChatService(rooms, messages);
        when(rooms.existsById(1L)).thenReturn(true);
        when(messages.save(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThatThrownBy(() -> chat.sendMessage(1L, new ChatMessageRequestDto("a@x.com", "   ")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> chat.sendMessage(1L, new ChatMessageRequestDto("a@x.com", null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> chat.sendMessage(1L,
                new ChatMessageRequestDto("a@x.com", "x".repeat(ChatMessage.MAX_CONTENT_LENGTH + 1))))
                .isInstanceOf(BusinessException.class);

        var response = chat.sendMessage(1L, new ChatMessageRequestDto("a@x.com", " hi\u0000 there\n"));
        assertThat(response.content()).isEqualTo("hi there");
    }
}
