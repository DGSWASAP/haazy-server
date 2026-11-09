package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageRepository chatMessageRepository;

    /** STOMP 메시지 전송 — 저장 후 ResponseDto 반환 */
    @Transactional
    public ChatMessageResponseDto sendMessage(Long chatRoomId, ChatMessageRequestDto request) {
        String content = normalizeContent(request == null ? null : request.content());
        // 방 전체(참여자 컬렉션 포함)를 불러올 필요가 없으므로 존재 여부만 확인한다.
        if (!chatRoomRepository.existsById(chatRoomId)) {
            throw new ChatRoomNotFoundException(chatRoomId);
        }

        ChatMessage chatMessage = ChatMessage.builder()
                .chatRoomId(chatRoomId)
                .content(content)
                .sender(request.username())
                .createdAt(LocalDateTime.now())
                .build();

        chatMessageRepository.save(chatMessage);
        return ChatMessageResponseDto.fromEntity(chatMessage);
    }

    /** 공백뿐인 메시지와 길이 초과 메시지를 거부하고, 줄바꿈/탭을 제외한 제어 문자를 제거한다. */
    static String normalizeContent(String raw) {
        if (raw == null) {
            throw new BusinessException(ErrorCode.CHAT_MESSAGE_CONTENT_REQUIRED);
        }
        String content = raw.replaceAll("[\\p{Cc}&&[^\\n\\t]]", "").strip();
        if (content.isEmpty()) {
            throw new BusinessException(ErrorCode.CHAT_MESSAGE_CONTENT_REQUIRED);
        }
        if (content.length() > ChatMessage.MAX_CONTENT_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        return content;
    }
}
