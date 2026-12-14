package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component @RequiredArgsConstructor @Slf4j
public class ChatRealtime {
    private final SimpMessagingTemplate broker;
    public record MessageCommitted(ChatMessageResponseDto message) {}
    public record ReadCommitted(ChatSyncDto.ReadReceipt receipt) {}
    @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
    public void message(MessageCommitted event) {
        try {broker.convertAndSend("/topic/chat."+event.message().chatRoomId(),event.message());}
        catch (RuntimeException failure) {
            // Broker exceptions can contain the entire frame, including headers and message text.
            log.warn("Chat broadcast failed ({})", failure.getClass().getSimpleName());
        }
    }
    @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
    public void read(ReadCommitted event) {
        try {broker.convertAndSend("/topic/chat."+event.receipt().chatRoomId()+".reads",event.receipt());}
        catch (RuntimeException failure) {
            log.warn("Chat read broadcast failed ({})", failure.getClass().getSimpleName());
        }
    }
}
