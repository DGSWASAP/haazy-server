package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.notification.entity.PushTypes.Kind;

import java.time.*;

public interface PushSender {
    record Message(
            String eventId,
            Long recipientId,
            Kind kind,
            Long contextId,
            Long referenceId,
            Long actionId,
            Instant expiresAt) {}

    enum Outcome {
        ACCEPTED,
        RETRY,
        UNREGISTERED,
        PERMANENT
    }

    record Result(Outcome outcome, String code, Duration retryAfter) {
        public static Result accepted() {
            return new Result(Outcome.ACCEPTED, null, Duration.ZERO);
        }

        public static Result retry(String code, Duration delay) {
            return new Result(Outcome.RETRY, code, delay);
        }
    }

    Result send(Message message, String token);
}
