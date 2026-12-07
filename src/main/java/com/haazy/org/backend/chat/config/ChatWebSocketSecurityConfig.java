package com.haazy.org.backend.chat.config;

import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.chat.security.ChatChannelInterceptor;
import com.haazy.org.backend.chat.security.ChatSessionExpiry;
import com.haazy.org.backend.chat.security.ChatOutboundInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

/**
 * 채팅 STOMP 채널에 인증 인터셉터를 등록한다.
 * (WebSocketConfig는 수정하지 않고, 별도 configurer로 추가한다.)
 */
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class ChatWebSocketSecurityConfig implements WebSocketMessageBrokerConfigurer {

    private final ChatChannelInterceptor chatChannelInterceptor;
    private final ChatSessionExpiry sessionExpiry;
    private final ChatRoomRepository rooms;

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.addDecoratorFactory(sessionExpiry);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(chatChannelInterceptor);
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChatOutboundInterceptor(sessionExpiry, rooms));
    }
}
