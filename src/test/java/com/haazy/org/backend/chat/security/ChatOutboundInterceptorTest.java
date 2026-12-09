package com.haazy.org.backend.chat.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.MessageBuilder;

class ChatOutboundInterceptorTest {
    @Test
    void aQueuedPayloadIsDroppedIfTheRecipientWasRevokedBeforeDelivery() {
        var sessions = mock(ChatSessionExpiry.class);
        var interceptor = new ChatOutboundInterceptor(sessions, mock(ChatRoomRepository.class));
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId("recipient");
        var message = MessageBuilder.createMessage(new byte[]{1}, headers.getMessageHeaders());
        when(sessions.canExchange("recipient")).thenReturn(true);
        assertThat(interceptor.beforeHandle(message, null, null)).isSameAs(message);
        when(sessions.canExchange("recipient")).thenReturn(false);
        assertThat(interceptor.beforeHandle(message, null, null)).isNull();
    }

    @Test
    void anOpenSubscriptionStopsReceivingRoomPayloadsAfterLeaving() {
        var sessions = mock(ChatSessionExpiry.class);
        var rooms = mock(ChatRoomRepository.class);
        var interceptor = new ChatOutboundInterceptor(sessions, rooms);
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId("recipient");
        headers.setDestination("/topic/chat.10.reads");
        var message = MessageBuilder.createMessage(new byte[]{1}, headers.getMessageHeaders());
        when(sessions.canExchange("recipient")).thenReturn(true);
        when(sessions.userId("recipient")).thenReturn(9L);
        when(rooms.hasMember(10L, 9L)).thenReturn(true, false);
        assertThat(interceptor.beforeHandle(message, null, null)).isSameAs(message);
        assertThat(interceptor.beforeHandle(message, null, null)).isNull();
    }

    @Test
    void handshakeAndDisconnectFramesCanStillComplete() {
        var interceptor = new ChatOutboundInterceptor(mock(ChatSessionExpiry.class), mock(ChatRoomRepository.class));
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.CONNECT_ACK);
        var message = MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
        assertThat(interceptor.beforeHandle(message, null, null)).isSameAs(message);
    }
}
