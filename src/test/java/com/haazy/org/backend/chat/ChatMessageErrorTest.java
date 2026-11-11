package com.haazy.org.backend.chat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.chat.controller.ChatMessageController;
import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.security.StompUser;
import com.haazy.org.backend.chat.service.ChatMessageService;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class ChatMessageErrorTest {
    @Test
    void validationErrorsAreDeliveredOnlyToTheSender() {
        var service = mock(ChatService.class);
        var messages = mock(SimpMessagingTemplate.class);
        var controller = new ChatMessageController(service, mock(ChatMessageService.class), messages);
        var sender = new StompUser(7L, "sender@example.com", Instant.now().plusSeconds(60), 0, null);
        when(service.sendMessage(eq(99L), eq(sender.id()), any(ChatMessageRequestDto.class)))
                .thenThrow(new BusinessException(ErrorCode.CHAT_MESSAGE_CONTENT_REQUIRED));

        controller.sendMessage(99L, new ChatMessageRequestDto(null, ""), sender);

        verify(messages).convertAndSendToUser(eq(sender.getName()), eq("/queue/chat.error"), any(Object.class));
        verify(messages).convertAndSendToUser(eq(sender.getName()), eq("/queue/chat.errors"), any(Object.class));
        verify(messages, never()).convertAndSend(eq("/topic/chat.error"), any(Object.class));
    }
}
