package com.haazy.org.backend.chat.security;

import com.haazy.org.backend.security.SharedRequestLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** One user bucket shared by WebSocket and REST sends. */
@Component
public class ChatSendLimiter {
    private final ChatRateLimiter limiter;

    public ChatSendLimiter(SharedRequestLimiter shared,
                           @Value("${chat.rate-limit.send-per-second:5}") double rate,
                           @Value("${chat.rate-limit.send-burst:10}") int burst) {
        limiter = new ChatRateLimiter(rate, burst, shared, "chat.send");
    }

    public boolean tryAcquire(Long userId) {
        return limiter.tryAcquire(userId);
    }
}
