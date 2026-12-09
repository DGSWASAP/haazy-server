package com.haazy.org.backend.chat.security;

import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ExecutorChannelInterceptor;

@RequiredArgsConstructor
public class ChatOutboundInterceptor implements ExecutorChannelInterceptor {

    private static final Pattern ROOM_TOPIC = Pattern.compile("/topic/chat\\.([0-9]+)(?:\\.reads)?");
    private final ChatSessionExpiry sessions;
    private final ChatRoomRepository rooms;

    @Override
    public Message<?> beforeHandle(Message<?> message, MessageChannel channel, MessageHandler handler) {
        if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) {
            return message;
        }
        String socketId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        if (!sessions.canExchange(socketId)) return null;
        String destination = SimpMessageHeaderAccessor.getDestination(message.getHeaders());
        if (destination == null) return message;
        var room = ROOM_TOPIC.matcher(destination);
        if (!room.matches()) return message;
        var userId = sessions.userId(socketId);
        return userId != null && rooms.hasMember(Long.parseLong(room.group(1)), userId) ? message : null;
    }
}
