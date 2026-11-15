package com.haazy.org.backend.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.haazy.org.backend.notification.config.PushProperties;
import com.haazy.org.backend.notification.entity.PushTypes.Kind;
import com.haazy.org.backend.notification.service.PushSender.Outcome;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

class FcmPushSenderTest {
    private record Reply(int status, String body, String retryAfter) {}

    private record Request(String path, String authorization, String body) {}

    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicReference<Reply> reply = new AtomicReference<>();
    private final AtomicReference<Request> request = new AtomicReference<>();
    private HttpServer server;
    private FcmPushSender sender;
    private PushSender.Message message;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/v1/projects/haazy-test/messages:send",
                exchange -> {
                    try (exchange) {
                        request.set(
                                new Request(
                                        exchange.getRequestURI().getPath(),
                                        exchange.getRequestHeaders().getFirst("Authorization"),
                                        new String(
                                                exchange.getRequestBody().readAllBytes(),
                                                StandardCharsets.UTF_8)));
                        var result = reply.get();
                        if (result.retryAfter() != null) {
                            exchange.getResponseHeaders().set("Retry-After", result.retryAfter());
                        }
                        byte[] bytes = result.body().getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(result.status(), bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                });
        server.start();
        var properties = new PushProperties();
        properties.setEnabled(true);
        var endpoint =
                URI.create(
                        "http://127.0.0.1:"
                                + server.getAddress().getPort()
                                + "/v1/projects/haazy-test/messages:send");
        sender =
                new FcmPushSender(
                        properties,
                        () -> "fake-oauth-token",
                        HttpClient.newHttpClient(),
                        json,
                        endpoint);
        message =
                new PushSender.Message(
                        UUID.randomUUID().toString(),
                        5L,
                        Kind.CHAT_MESSAGE,
                        10L,
                        20L,
                        null,
                        Instant.now().plus(Duration.ofMinutes(5)));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void sendsTheV1PayloadWithGenericPreviewAndStablePlatformIdentifiers() {
        reply.set(new Reply(200, "{\"name\":\"projects/haazy-test/messages/provider-id\"}", null));
        assertThat(sender.send(message, "fake-device-token").outcome()).isEqualTo(Outcome.ACCEPTED);

        var received = request.get();
        assertThat(received.path()).isEqualTo("/v1/projects/haazy-test/messages:send");
        assertThat(received.authorization()).isEqualTo("Bearer fake-oauth-token");
        var payload = json.readTree(received.body()).path("message");
        assertThat(payload.path("token").asText()).isEqualTo("fake-device-token");
        assertThat(payload.path("data").path("eventId").asText()).isEqualTo(message.eventId());
        assertThat(payload.path("data").path("recipientId").asText()).isEqualTo("5");
        assertThat(payload.path("data").path("chatRoomId").asText()).isEqualTo("10");
        assertThat(payload.path("data").path("messageId").asText()).isEqualTo("20");
        assertThat(payload.path("android").path("notification").path("tag").asText())
                .isEqualTo(message.eventId());
        assertThat(payload.path("apns").path("headers").path("apns-collapse-id").asText())
                .isEqualTo(message.eventId());
        assertThat(payload.path("notification").path("body").asText())
                .isEqualTo("새 채팅 메시지가 도착했어요.");
        assertThat(received.body())
                .doesNotContain("nickname", "email", "password", "fake-oauth-token");
    }

    @ParameterizedTest
    @CsvSource({
        "404, UNREGISTERED, UNREGISTERED",
        "404, NOT_FOUND, RETRY",
        "400, INVALID_ARGUMENT, PERMANENT",
        "403, SENDER_ID_MISMATCH, RETRY",
        "503, UNAVAILABLE, RETRY"
    })
    void separatesConfirmedInvalidTokensFromProviderAndPayloadErrors(
            int status, String errorCode, Outcome expected) {
        reply.set(
                new Reply(
                        status,
                        """
{"error":{"details":[{"@type":"type.googleapis.com/google.firebase.fcm.v1.FcmError","errorCode":"%s"}]}}
"""
                                .formatted(errorCode),
                        null));
        assertThat(sender.send(message, "fake-device-token").outcome()).isEqualTo(expected);
    }

    @Test
    void honorsProviderRetryAfterAndRejectsAnEmptySuccessBody() {
        reply.set(new Reply(429, "{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}", "97"));
        var retry = sender.send(message, "fake-device-token");
        assertThat(retry.outcome()).isEqualTo(Outcome.RETRY);
        assertThat(retry.retryAfter()).isEqualTo(Duration.ofSeconds(97));

        reply.set(new Reply(200, "{}", null));
        assertThat(sender.send(message, "fake-device-token").outcome()).isEqualTo(Outcome.RETRY);
    }
}
