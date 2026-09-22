package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatMessageService {

    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageRepository chatMessageRepository;

    /** 채팅방 메시지 히스토리 조회 (시간 오름차순) */
    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> getMessages(Long chatRoomId) {
        // 채팅방 존재 여부 검증
        chatRoomRepository.findById(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));

        return chatMessageRepository.findByChatRoomIdOrderByCreatedAtAsc(chatRoomId)
                .stream()
                .map(ChatMessageResponseDto::fromEntity)
                .collect(Collectors.toList());
    }
}
