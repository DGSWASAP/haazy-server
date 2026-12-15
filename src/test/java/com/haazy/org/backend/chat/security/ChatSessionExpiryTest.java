package com.haazy.org.backend.chat.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.haazy.org.backend.security.RefreshSessionRevoked;
import com.haazy.org.backend.security.UserSecurityChanged;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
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

            verify(revoked, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Session revoked"));
            verify(healthy, never()).close(any());
        } finally {
            withChecker.shutdown();
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void revalidationSurvivesACheckerFailure(CapturedOutput output) throws Exception {
        ChatSessionExpiry failing = new ChatSessionExpiry(users -> {
            throw new IllegalStateException("db down");
        }, 0, 100, 10, "");
        try {
            WebSocketSession socket = openSocket(failing, "s", "10.0.0.1");
            failing.schedule("s", new StompUser(1L, "a@example.com", Instant.now().plusSeconds(60), 0, null));

            failing.revalidate(); // 예외가 밖으로 새면 주기 작업이 영구 중단된다.
            assertThat(failing.canExchange("s")).isFalse();
            verify(socket, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Session validation unavailable"));
            assertThat(output.getAll()).contains("Chat session revalidation failed", "IllegalStateException")
                    .doesNotContain("db down");
        } finally {
            failing.shutdown();
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void socketCloseFailureOmitsTheSocketIdAndTransportDetails(CapturedOutput output) throws Exception {
        var socket = openSocket(expiry, "fixture-socket-id", "127.0.0.1");
        doThrow(new IOException("synthetic close detail")).when(socket).close(any());

        expiry.closeSocket("fixture-socket-id", "Closing");

        await().atMost(Duration.ofSeconds(2)).untilAsserted(() ->
                assertThat(output.getAll()).contains("Failed to close chat session", "IOException"));
        assertThat(output.getAll()).doesNotContain("fixture-socket-id", "synthetic close detail");
    }

    @Test
    void limitsUnauthenticatedSocketsPerAddressSoOneHostCannotBlockEveryoneElse() throws Exception {
        ChatSessionExpiry limited = new ChatSessionExpiry(null, 0, 100, 2, "");
        try {
            WebSocketSession first = openSocket(limited, "1", "10.0.0.9");
            WebSocketSession second = openSocket(limited, "2", "10.0.0.9");
            WebSocketSession third = openSocket(limited, "3", "10.0.0.9");
            WebSocketSession otherHost = openSocket(limited, "4", "10.0.0.10");

            verify(third, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Too many pending connections"));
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

    @Test
    void validationLeaseExpiresEvenIfTheDatabaseCheckHasNotReturned() throws Exception {
        ChatSessionExpiry checked = new ChatSessionExpiry(users -> Set.of(), 0, 100, 10, "");
        try {
            openSocket(checked, "lease", "10.0.0.1");
            checked.schedule("lease", new StompUser(1L, "a@example.com", Instant.now().plusSeconds(60), 0, null));
            assertThat(checked.canExchange("lease")).isTrue();
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(checked.canExchange("lease")).isFalse());
        } finally {
            checked.shutdown();
        }
    }

    @Test
    void blockedSocketClosuresCannotOccupyTheExpiryScheduler() throws Exception {
        var blocked = new CountDownLatch(8);
        var release = new CountDownLatch(1);
        try {
            for (int i = 0; i < 8; i++) {
                String id = "blocked-" + i;
                WebSocketSession socket = openSocket(expiry, id, "10.0.0." + (i + 1));
                doAnswer(call -> {
                    blocked.countDown();
                    release.await(5, TimeUnit.SECONDS);
                    return null;
                }).when(socket).close(any());
                expiry.schedule(id, new StompUser(1L, "a@example.com", Instant.now(), 0, null));
            }
            assertThat(blocked.await(2, TimeUnit.SECONDS)).isTrue();
            WebSocketSession next = openSocket(expiry, "next", "10.0.0.100");
            expiry.schedule("next", new StompUser(2L, "b@example.com", Instant.now(), 0, null));
            verify(next, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Token expired"));
        } finally {
            release.countDown();
        }
    }

    @Test
    void ipv6TrustedProxyWrittenInShortFormStillSeparatesClientsBehindIt() throws Exception {
        // 설정은 ::1, 실제 접속 주소 표기는 0:0:0:0:0:0:0:1 이어도 같은 프록시로 인식해야 한다.
        ChatSessionExpiry limited = new ChatSessionExpiry(null, 0, 100, 1, "::1");
        try {
            WebSocketSession first = openSocket(limited, "1", "::1", "203.0.113.1");
            WebSocketSession second = openSocket(limited, "2", "::1", "203.0.113.2");
            WebSocketSession sameClient = openSocket(limited, "3", "::1", "203.0.113.1");

            verify(sameClient, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Too many pending connections"));
            verify(first, never()).close(any());
            verify(second, never()).close(any());
        } finally {
            limited.shutdown();
        }
    }

    @Test
    void repeatedForwardingHeaderIsIgnoredSoTheProxyAddressIsUsed() throws Exception {
        ChatSessionExpiry limited = new ChatSessionExpiry(null, 0, 100, 1, "10.0.0.1");
        try {
            WebSocketSession first = openSocket(limited, "1", "10.0.0.1", "203.0.113.1", "203.0.113.9");
            WebSocketSession second = openSocket(limited, "2", "10.0.0.1", "203.0.113.2", "203.0.113.9");

            verify(second, timeout(2000)).close(CloseStatus.POLICY_VIOLATION.withReason("Too many pending connections"));
            verify(first, never()).close(any());
        } finally {
            limited.shutdown();
        }
    }

    private WebSocketSession openSocket() throws Exception {
        return openSocket(expiry, "session", "10.1.1.1");
    }

    private WebSocketSession openSocket(ChatSessionExpiry target, String id, String address,
                                       String... forwardedFor) throws Exception {
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn(id);
        when(socket.getRemoteAddress()).thenReturn(new InetSocketAddress(address, 40000));
        if (forwardedFor.length > 0) {
            HttpHeaders headers = new HttpHeaders();
            for (String value : forwardedFor) {
                headers.add("X-Real-IP", value);
            }
            when(socket.getHandshakeHeaders()).thenReturn(headers);
        }
        target.decorate(mock(WebSocketHandler.class)).afterConnectionEstablished(socket);
        return socket;
    }
}
