package com.haazy.org.backend.chat.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.security.RefreshSessionRevoked;
import com.haazy.org.backend.security.UserDeleted;
import com.haazy.org.backend.security.UserSecurityChanged;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.stream.Collectors;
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
        expiry.closeAfterPasswordChange(new UserSecurityChanged(1L, 1));

        verify(socket, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Credentials changed"));
    }

    @Test
    void closesEverySocketOfADeletedUser() throws Exception {
        WebSocketSession socket = openSocket();
        expiry.schedule("session", new StompUser(1L, "a@example.com", Instant.now().plusSeconds(60), 0, null));
        expiry.closeAfterUserDeleted(new UserDeleted(1L));

        verify(socket, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("User deleted"));
    }

    @Test
    void closesSocketsOfALoggedOutSessionUsingTheSessionIndex() throws Exception {
        WebSocketSession socket = openSocket();
        expiry.schedule("session", new StompUser(1L, "a@example.com", Instant.now().plusSeconds(60), 0, 77L));
        expiry.closeAfterLogout(new RefreshSessionRevoked(77L));

        verify(socket, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Session revoked"));
    }

    @Test
    void revalidationClosesSocketsThatWereRevokedOnAnotherInstance() throws Exception {
        ChatSessionExpiry withChecker = new ChatSessionExpiry(
                users -> users.stream().filter(user -> user.id() == 1L).collect(Collectors.toSet()),
                0, 100, 10, "");
        try {
            WebSocketSession revoked = openSocket(withChecker, "revoked", "10.0.0.1");
            WebSocketSession healthy = openSocket(withChecker, "healthy", "10.0.0.2");
            withChecker.schedule("revoked", new StompUser(1L, "a@example.com", Instant.now().plusSeconds(60), 0, null));
            withChecker.schedule("healthy", new StompUser(2L, "b@example.com", Instant.now().plusSeconds(60), 0, null));

            withChecker.revalidate();

            verify(revoked).close(CloseStatus.POLICY_VIOLATION.withReason("Session revoked"));
            verify(healthy, never()).close(any());
        } finally {
            withChecker.shutdown();
        }
    }

    @Test
    void revalidationSurvivesACheckerFailure() throws Exception {
        ChatSessionExpiry failing = new ChatSessionExpiry(users -> {
            throw new IllegalStateException("db down");
        }, 0, 100, 10, "");
        try {
            openSocket(failing, "s", "10.0.0.1");
            failing.schedule("s", new StompUser(1L, "a@example.com", Instant.now().plusSeconds(60), 0, null));

            failing.revalidate(); // 예외가 밖으로 새면 주기 작업이 영구 중단된다.
        } finally {
            failing.shutdown();
        }
    }

    @Test
    void limitsUnauthenticatedSocketsPerAddressSoOneHostCannotBlockEveryoneElse() throws Exception {
        ChatSessionExpiry limited = new ChatSessionExpiry(null, 0, 100, 2, "");
        try {
            WebSocketSession first = openSocket(limited, "1", "10.0.0.9");
            WebSocketSession second = openSocket(limited, "2", "10.0.0.9");
            WebSocketSession third = openSocket(limited, "3", "10.0.0.9");
            WebSocketSession otherHost = openSocket(limited, "4", "10.0.0.10");

            verify(third).close(CloseStatus.POLICY_VIOLATION.withReason("Too many pending connections"));
            verify(first, never()).close(any());
            verify(second, never()).close(any());
            verify(otherHost, never()).close(any());
        } finally {
            limited.shutdown();
        }
    }

    @Test
    void authenticatingFreesThePendingSlot() throws Exception {
        ChatSessionExpiry limited = new ChatSessionExpiry(null, 0, 100, 1, "");
        try {
            openSocket(limited, "1", "10.0.0.9");
            limited.schedule("1", new StompUser(1L, "a@example.com", Instant.now().plusSeconds(60), 0, null));
            WebSocketSession next = openSocket(limited, "2", "10.0.0.9");

            verify(next, never()).close(any());
        } finally {
            limited.shutdown();
        }
    }

    private WebSocketSession openSocket() throws Exception {
        return openSocket(expiry, "session", "10.1.1.1");
    }

    private WebSocketSession openSocket(ChatSessionExpiry target, String id, String address) throws Exception {
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn(id);
        when(socket.getRemoteAddress()).thenReturn(new InetSocketAddress(address, 40000));
        target.decorate(mock(WebSocketHandler.class)).afterConnectionEstablished(socket);
        return socket;
    }
}
