package com.haazy.org.backend.chat.security;

import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ExecutorChannelInterceptor;

@RequiredArgsConstructor
public class ChatOutboundInterceptor implements ExecutorChannelInterceptor {

    private final ChatSessionExpiry sessions;

    @Override
    public Message<?> beforeHandle(Message<?> message, MessageChannel channel, MessageHandler handler) {
        if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) {
            return message;
        }
        String socketId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        return sessions.canExchange(socketId) ? message : null;
    }
}
