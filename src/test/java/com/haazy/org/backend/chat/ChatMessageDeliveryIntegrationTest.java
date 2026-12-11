package com.haazy.org.backend.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.SimpleMessageConverter;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:chat-delivery;MODE=MariaDB;DB_CLOSE_DELAY=-1")
class ChatMessageDeliveryIntegrationTest {

    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired RefreshSessionService sessions;
    @Autowired ObjectMapper json;
    @Autowired SimpleBrokerMessageHandler broker;

    @Test
    void authenticatedMessageIsDeliveredToTheOtherParticipantAndAvailableInHttpHistory() throws Exception {
        User sender = createUser();
        User recipient = createUser();
        String senderToken = sessions.issue(sender).accessToken();
        String recipientToken = sessions.issue(recipient).accessToken();
        WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
        stomp.setMessageConverter(new SimpleMessageConverter());
        List<StompSession> connections = new ArrayList<>();

        try (HttpClient http = HttpClient.newHttpClient()) {
            String request = json.writeValueAsString(new ChatRoomDto.CreateRequest("Delivery", Set.of(recipient.getEmail())));
            var created = http.send(HttpRequest.newBuilder(uri("/api/chat/rooms"))
                    .header("Authorization", "Bearer " + senderToken)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(request)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(created.statusCode()).isEqualTo(200);
            long roomId = json.readTree(created.body()).path("id").asLong();
            assertThat(roomId).isPositive();

            StompSession receiver = connect(stomp, recipientToken, connections);
            StompSession publisher = connect(stomp, senderToken, connections);
            var delivered = new LinkedBlockingQueue<byte[]>();
            String destination = "/topic/chat." + roomId;
            var subscription = receiver.subscribe(destination, new StompFrameHandler() {
                @Override
                public Type getPayloadType(StompHeaders headers) {
                    return byte[].class;
                }

                @Override
                public void handleFrame(StompHeaders headers, Object payload) {
                    delivered.add((byte[]) payload);
                }
            });

            // Wait for the broker to register the subscription before publishing; no timing sleeps.
            var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
            headers.setDestination(destination);
            var query = MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
            await().atMost(Duration.ofSeconds(5)).until(() -> broker.getSubscriptionRegistry()
                    .findSubscriptions(query).values().stream()
                    .anyMatch(ids -> ids.contains(subscription.getSubscriptionId())));

            var sendHeaders = new StompHeaders();
            sendHeaders.setDestination("/app/chat." + roomId);
            sendHeaders.setContentType(MediaType.APPLICATION_JSON);
            publisher.send(sendHeaders, json.writeValueAsBytes(Map.of("content", "  live chat  ")));

            byte[] payload = delivered.poll(5, TimeUnit.SECONDS);
            assertThat(payload).isNotNull();
            var message = json.readTree(payload);
            assertThat(message.get("username").asText()).isEmpty();
            assertThat(message.path("senderId").asLong()).isEqualTo(sender.getId());
            assertThat(message.path("senderNickname").asText()).isEqualTo(sender.getNickname());
            assertThat(message.path("content").asText()).isEqualTo("live chat");
            assertThat(message.path("chatRoomId").asLong()).isEqualTo(roomId);

            var history = http.send(HttpRequest.newBuilder(uri("/api/chat/rooms/" + roomId + "/messages"))
                    .header("Authorization", "Bearer " + recipientToken).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertThat(history.statusCode()).isEqualTo(200);
            var stored = json.readTree(history.body());
            assertThat(stored.size()).isEqualTo(1);
            assertThat(stored.get(0).path("id").asLong()).isEqualTo(message.path("id").asLong());
            assertThat(stored.get(0).path("content").asText()).isEqualTo("live chat");
            assertThat(stored.get(0).get("username").asText()).isEmpty();
            assertThat(stored.get(0).path("senderId").asLong()).isEqualTo(sender.getId());
        } finally {
            connections.stream().filter(StompSession::isConnected).forEach(StompSession::disconnect);
            stomp.stop();
        }
    }

    private StompSession connect(WebSocketStompClient client, String token, List<StompSession> connections) throws Exception {
        var headers = new StompHeaders();
        headers.add("Authorization", "Bearer " + token);
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws",
                new WebSocketHttpHeaders(), headers, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
        connections.add(session);
        return session;
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private User createUser() {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.com")
                .password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());
    }
}
