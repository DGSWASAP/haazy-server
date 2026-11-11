package com.haazy.org.backend.chat.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:remote-revocation;MODE=MariaDB;DB_CLOSE_DELAY=-1")
class ChatRemoteRevocationIntegrationTest {
    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired RefreshSessionService sessions;
    @Autowired JwtProvider jwt;
    @Autowired JdbcTemplate jdbc;

    enum Change { PASSWORD, LOGOUT, DELETE }

    @ParameterizedTest
    @EnumSource(Change.class)
    void detectsRemoteChangesWithoutAnyLocalSecurityEvent(Change change) throws Exception {
        User user = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@remote.test")
                .password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());
        String token = sessions.issue(user).accessToken();
        Long sessionId = jwt.getPrincipal(jwt.parseClaims(token)).sessionId();
        var connected = new CompletableFuture<Void>();
        var closed = new CompletableFuture<CloseStatus>();
        var handler = new TextWebSocketHandler() {
            @Override
            public void afterConnectionEstablished(WebSocketSession socket) throws Exception {
                socket.sendMessage(new TextMessage("CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer " + token + "\n\n\0"));
            }
            @Override
            protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
                if (message.getPayload().startsWith("CONNECTED")) connected.complete(null);
            }
            @Override
            public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
                closed.complete(status);
            }
        };
        try (WebSocketSession socket = new StandardWebSocketClient()
                .execute(handler, "ws://localhost:" + port + "/ws").get(5, TimeUnit.SECONDS)) {
            connected.get(5, TimeUnit.SECONDS);
            // Raw committed SQL models a change made by a different app instance.
            switch (change) {
                case PASSWORD -> jdbc.update("update users set security_version=security_version+1 where id=?", user.getId());
                case LOGOUT -> jdbc.update("delete from refresh_sessions where id=?", sessionId);
                case DELETE -> jdbc.update("delete from users where id=?", user.getId());
            }
            assertThat(closed.get(3, TimeUnit.SECONDS).getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
        }
    }
}
