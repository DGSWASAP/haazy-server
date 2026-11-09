package com.haazy.org.backend.chat.security;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.security.UserSecurityChanged;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;

class ChatSessionExpiryTest {

    private final ChatSessionExpiry expiry = new ChatSessionExpiry();

    @AfterEach
    void closeScheduler() {
        expiry.shutdown();
    }

    @Test
    void closesAnExpiredSocketWithoutWaitingForAnInboundFrame() throws Exception {
        WebSocketSession socket = openSocket();
        expiry.schedule("session", new StompUser(1L, "a@example.com", Instant.now(), 0, null));

        verify(socket, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Token expired"));
    }

    @Test
    void closesAnExistingSocketWhenItsCredentialsChange() throws Exception {
        WebSocketSession socket = openSocket();
        expiry.schedule("session", new StompUser(1L, "a@example.com", Instant.now().plusSeconds(60), 0, null));
        expiry.closeAfterSecurityChange(new UserSecurityChanged(1L, 1));

        verify(socket, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Account security changed"));
    }

    private WebSocketSession openSocket() throws Exception {
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn("session");
        expiry.decorate(mock(WebSocketHandler.class)).afterConnectionEstablished(socket);
        return socket;
    }
}
