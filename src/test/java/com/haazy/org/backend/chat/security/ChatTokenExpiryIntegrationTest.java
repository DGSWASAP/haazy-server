package com.haazy.org.backend.chat.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.AdminUserService;
import com.haazy.org.backend.user.service.RefreshSessionService;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:chat-expiry;MODE=MariaDB;DB_CLOSE_DELAY=-1")
class ChatTokenExpiryIntegrationTest {

    @LocalServerPort int port;
    @Value("${jwt.secret}") String secret;
    @Autowired UserRepository users;
    @Autowired AdminUserService admins;
    @Autowired RefreshSessionService sessions;

    @Test
    void closesIdleStompConnectionWhenItsTokenExpires() throws Exception {
        User user = createUser();
        JwtProvider shortLived = new JwtProvider(secret, 4000);
        assertSocketCloses(shortLived.createAccessToken(user), () -> {}, "Token expired");
    }

    @Test
    void deletingAUserClosesTheirAlreadyAuthenticatedSocket() throws Exception {
        User user = createUser();
        String access = sessions.issue(user).accessToken();
        assertSocketCloses(access, () -> admins.delete(user.getEmail(), -1L), "Account security changed");
        assertThat(users.findById(user.getId())).isEmpty();
    }

    private User createUser() {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.com")
                .password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());
    }

    private void assertSocketCloses(String accessToken, Runnable afterConnect, String reason) throws Exception {
        var connected = new CompletableFuture<Void>();
        var closed = new CompletableFuture<CloseStatus>();
        var handler = new TextWebSocketHandler() {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                session.sendMessage(new TextMessage("CONNECT\naccept-version:1.2\nhost:localhost\n"
                        + "Authorization:Bearer " + accessToken + "\n\n\0"));
            }

            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                if (message.getPayload().startsWith("CONNECTED")) {
                    connected.complete(null);
                }
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
                closed.complete(status);
            }
        };

        try (WebSocketSession socket = new StandardWebSocketClient()
                .execute(handler, "ws://localhost:" + port + "/ws").get(5, TimeUnit.SECONDS)) {
            connected.get(5, TimeUnit.SECONDS);
            afterConnect.run();
            assertThat(closed.get(8, TimeUnit.SECONDS))
                    .isEqualTo(CloseStatus.POLICY_VIOLATION.withReason(reason));
        }
    }
}
