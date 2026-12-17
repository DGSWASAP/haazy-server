package com.haazy.org.backend.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.chat.controller.ChatMessageController;
import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.dto.ChatSyncDto;
import com.haazy.org.backend.chat.security.StompUser;
import com.haazy.org.backend.chat.service.ChatMessageService;
import com.haazy.org.backend.chat.service.ChatRealtime;
import com.haazy.org.backend.chat.service.ChatService;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class ChatMessageErrorTest {
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void brokerFailureRecordsTheOperationWithoutMessageDetails(CapturedOutput output) {
        var broker = mock(SimpMessagingTemplate.class);
        var realtime = new ChatRealtime(broker);
        doThrow(new MessageDeliveryException("synthetic transport detail"))
                .when(broker).convertAndSend(anyString(), any(Object.class));

        realtime.message(new ChatRealtime.MessageCommitted(
                ChatMessageResponseDto.systemNotice(41L, "연결 확인")));
        realtime.read(new ChatRealtime.ReadCommitted(
                new ChatSyncDto.ReadReceipt(41L, 42L, 43L, LocalDateTime.now())));

        assertThat(output.getAll()).contains("Chat broadcast failed", "Chat read broadcast failed",
                        "MessageDeliveryException")
                .doesNotContain("synthetic transport detail", "연결 확인");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void frameFailureKeepsThePrivateReplyWithoutLoggingTheAccount(CapturedOutput output) {
        var broker = mock(SimpMessagingTemplate.class);
        var controller = new ChatMessageController(mock(ChatService.class), mock(ChatMessageService.class), broker);
        var sender = new StompUser(824305173L, "fixture@example.invalid", Instant.now().plusSeconds(60), 0, null);

        controller.invalidMessage(new IllegalStateException("synthetic detail"), sender);

        verify(broker).convertAndSendToUser(eq(sender.getName()), eq("/queue/chat.errors"), any(Object.class));
        assertThat(output.getAll()).contains("Chat frame failed", "IllegalStateException")
                .doesNotContain("824305173", "fixture@example.invalid", "synthetic detail");
    }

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
