package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.notification.config.PushProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class FcmPushSender implements PushSender {
    public interface AccessToken {
        String get() throws IOException;

        default void invalidate() {}
    }

    private final PushProperties properties;
    private final AccessToken accessToken;
    private final HttpClient http;
    private final JsonMapper json;
    private final URI endpoint;

    public FcmPushSender(
            PushProperties properties, AccessToken token, HttpClient http, JsonMapper json) {
        this(
                properties,
                token,
                http,
                json,
                URI.create(
                        "https://fcm.googleapis.com/v1/projects/"
                                + (properties.isEnabled() ? properties.getProjectId() : "disabled")
                                + "/messages:send"));
    }

    FcmPushSender(
            PushProperties properties,
            AccessToken token,
            HttpClient http,
            JsonMapper json,
            URI endpoint) {
        this.properties = properties;
        accessToken = token;
        this.http = http;
        this.json = json;
        this.endpoint = endpoint;
    }

    @Override
    public Result send(Message message, String token) {
        if (!properties.isEnabled()) return Result.retry("DISABLED", Duration.ofMinutes(1));
        try {
            String bearer = accessToken.get();
            var request =
                    HttpRequest.newBuilder(endpoint)
                            .timeout(Duration.ofSeconds(15))
                            .header("Authorization", "Bearer " + bearer)
                            .header("Content-Type", "application/json; charset=utf-8")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            json.writeValueAsString(payload(message, token))))
                            .build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                JsonNode root = json.readTree(response.body());
                return root.path("name").asText("").isBlank()
                        ? Result.retry("INVALID_PROVIDER_RESPONSE", Duration.ofMinutes(1))
                        : Result.accepted();
            }
            String code = errorCode(response.body());
            if (response.statusCode() == 404 && code.equals("UNREGISTERED")) {
                return new Result(Outcome.UNREGISTERED, "UNREGISTERED", Duration.ZERO);
            }
            Duration delay =
                    retryAfter(
                            response.headers().firstValue("Retry-After").orElse(null),
                            Instant.now());
            if (response.statusCode() == 401) accessToken.invalidate();
            if (response.statusCode() == 429
                    || response.statusCode() >= 500
                    || response.statusCode() == 401
                    || response.statusCode() == 403
                    || (response.statusCode() == 404 && !code.equals("UNREGISTERED")))
                return Result.retry(
                        response.statusCode() == 429
                                ? "QUOTA"
                                : response.statusCode() == 401 || response.statusCode() == 403
                                        ? "PROVIDER_AUTH"
                                        : "PROVIDER_UNAVAILABLE",
                        delay);
            return new Result(Outcome.PERMANENT, "INVALID_PROVIDER_REQUEST", Duration.ZERO);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.retry("INTERRUPTED", Duration.ofMinutes(1));
        } catch (IOException | RuntimeException e) {
            return Result.retry("TRANSPORT", Duration.ofMinutes(1));
        }
    }

    private Map<String, Object> payload(Message m, String token) {
        var data = new LinkedHashMap<String, String>();
        data.put("eventId", m.eventId());
        data.put("recipientId", m.recipientId().toString());
        data.put("type", m.kind().name());
        boolean chat =
                m.kind() == com.haazy.org.backend.notification.entity.PushTypes.Kind.CHAT_MESSAGE;
        boolean invitation = m.kind() == com.haazy.org.backend.notification.entity.PushTypes.Kind.CHAT_INVITATION;
        data.put(chat || invitation ? "chatRoomId" : "errandId", m.contextId().toString());
        if (m.referenceId() != null)
            data.put(chat ? "messageId" : "referenceId", m.referenceId().toString());
        if (m.actionId() != null) data.put("actionId", m.actionId().toString());
        long ttl =
                Math.max(
                        0,
                        Math.min(
                                86400,
                                Duration.between(Instant.now(), m.expiresAt()).getSeconds()));
        String body = invitation ? "새 채팅방 초대가 도착했어요."
                : chat ? "새 채팅 메시지가 도착했어요." : "심부름 처리 상태가 변경됐어요.";
        return Map.of(
                "message",
                Map.of(
                        "token",
                        token,
                        "notification",
                        Map.of("title", "haazy", "body", body),
                        "data",
                        data,
                        "android",
                        Map.of(
                                "priority",
                                "HIGH",
                                "ttl",
                                ttl + "s",
                                "notification",
                                Map.of("channel_id", "haazy_updates", "tag", m.eventId())),
                        "apns",
                        Map.of(
                                "headers",
                                Map.of(
                                        "apns-push-type",
                                        "alert",
                                        "apns-priority",
                                        "10",
                                        "apns-collapse-id",
                                        m.eventId(),
                                        "apns-expiration",
                                        Long.toString(m.expiresAt().getEpochSecond())),
                                "payload",
                                Map.of("aps", Map.of("sound", "default")))));
    }

    private String errorCode(String body) {
        try {
            for (var detail : json.readTree(body).path("error").path("details")) {
                if ("type.googleapis.com/google.firebase.fcm.v1.FcmError"
                        .equals(detail.path("@type").asText()))
                    return detail.path("errorCode").asText("");
            }
        } catch (RuntimeException ignored) {
        }
        return "UNKNOWN";
    }

    static Duration retryAfter(String value, Instant now) {
        if (value != null)
            try {
                long seconds = Long.parseLong(value);
                return Duration.ofSeconds(Math.max(60, Math.min(seconds, 604800)));
            } catch (NumberFormatException ignored) {
                try {
                    return Duration.ofSeconds(
                            Math.max(
                                    60,
                                    Duration.between(
                                                    now,
                                                    ZonedDateTime.parse(
                                                                    value,
                                                                    DateTimeFormatter
                                                                            .RFC_1123_DATE_TIME)
                                                            .toInstant())
                                            .getSeconds()));
                } catch (RuntimeException invalid) {
                }
            }
        return Duration.ofMinutes(1);
    }
}
