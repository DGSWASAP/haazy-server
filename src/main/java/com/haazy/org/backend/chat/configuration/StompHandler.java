package com.haazy.org.backend.chat.configuration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class StompHandler implements ChannelInterceptor {

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        StompCommand command = accessor.getCommand();

        if (command == StompCommand.CONNECT) {
            log.info("STOMP 연결 요청: {}", accessor.getSessionId());
        } else if (command == StompCommand.DISCONNECT) {
            log.info("STOMP 연결 해제: {}", accessor.getSessionId());
        } else if (command == StompCommand.SUBSCRIBE) {
            log.info("구독 요청: session={}, destination={}", accessor.getSessionId(), accessor.getDestination());
        } else if (command == StompCommand.UNSUBSCRIBE) {
            log.info("구독 해제: session={}, destination={}", accessor.getSessionId(), accessor.getDestination());
        } else if (command == StompCommand.SEND) {
            log.info("메시지 전송: session={}, destination={}", accessor.getSessionId(), accessor.getDestination());
        }

        return message;
    }
}
