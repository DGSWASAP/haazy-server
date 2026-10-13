package com.haazy.org.backend.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.haazy.org.backend.chat.controller.ChatMessageController;
import com.haazy.org.backend.chat.service.ChatMessageService;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.chat.service.ChatMessageService;
import com.haazy.org.backend.config.WebSocketConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;

@SpringJUnitConfig(classes = {
        WebSocketConfig.class, ChatMessageController.class, ChatMessagingContextTest.TestConfig.class
})
@WebAppConfiguration
class ChatMessagingContextTest {
    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private ChatMessageController controller;

    @Test
    void chatControllerCanStartWithMessageBroker() {
        assertThat(messagingTemplate).isNotNull();
        assertThat(controller).isNotNull();
    }

    @Configuration
    static class TestConfig {
        @Bean
        ChatMessageService chatMessageService() {
            return mock(ChatMessageService.class);
        }

        @Bean
        ChatService chatService() {
            return mock(ChatService.class);
        }

        @Bean
        ChatMessageService chatMessageService() {
            return mock(ChatMessageService.class);
        }
    }
}
