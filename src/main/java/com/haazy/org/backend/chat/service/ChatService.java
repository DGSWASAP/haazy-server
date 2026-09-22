package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageRepository chatMessageRepository;

    /** STOMP 메시지 전송 — 저장 후 ResponseDto 반환 */
    @Transactional
    public ChatMessageResponseDto sendMessage(Long chatRoomId, ChatMessageRequestDto request) {
        chatRoomRepository.findById(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));

        ChatMessage chatMessage = ChatMessage.builder()
                .chatRoomId(chatRoomId)
                .content(request.content())
                .sender(request.username())
                .createdAt(LocalDateTime.now())
                .build();

        chatMessageRepository.save(chatMessage);
        return ChatMessageResponseDto.fromEntity(chatMessage);
    }

    /** 채팅방 메시지 히스토리 조회 (시간 오름차순) */
    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> getMessages(Long chatRoomId) {
        chatRoomRepository.findById(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));

        return chatMessageRepository.findByChatRoomIdOrderByCreatedAtAsc(chatRoomId)
                .stream()
                .map(ChatMessageResponseDto::fromEntity)
                .collect(Collectors.toList());
    }

    /** 채팅방 생성 */
    @Transactional
    public ChatRoom createChatRoom(String name, Set<String> participants) {
        ChatRoom chatRoom = ChatRoom.builder()
                .name(name)
                .participants(participants)
                .createdAt(LocalDateTime.now())
                .build();
        return chatRoomRepository.save(chatRoom);
    }
}
