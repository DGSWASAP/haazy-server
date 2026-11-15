package com.haazy.org.backend.chat.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.MessageBuilder;

class ChatOutboundInterceptorTest {
    @Test
    void aQueuedPayloadIsDroppedIfTheRecipientWasRevokedBeforeDelivery() {
        var sessions = mock(ChatSessionExpiry.class);
        var interceptor = new ChatOutboundInterceptor(sessions);
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId("recipient");
        var message = MessageBuilder.createMessage(new byte[]{1}, headers.getMessageHeaders());
        when(sessions.canExchange("recipient")).thenReturn(true);
        assertThat(interceptor.beforeHandle(message, null, null)).isSameAs(message);
        when(sessions.canExchange("recipient")).thenReturn(false);
        assertThat(interceptor.beforeHandle(message, null, null)).isNull();
    }

    @Test
    void handshakeAndDisconnectFramesCanStillComplete() {
        var interceptor = new ChatOutboundInterceptor(mock(ChatSessionExpiry.class));
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.CONNECT_ACK);
        var message = MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
        assertThat(interceptor.beforeHandle(message, null, null)).isSameAs(message);
    }
}
