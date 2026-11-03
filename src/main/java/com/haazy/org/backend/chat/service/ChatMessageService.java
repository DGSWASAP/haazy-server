package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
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

    /**
     * 채팅방 메시지 히스토리 조회 (시간 오름차순)
     * 본인이 참여 중인 방의 메시지만 조회 가능
     */
    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> getMessages(Long chatRoomId, String callerEmail) {
        ChatRoom chatRoom = chatRoomRepository.findById(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));

        // 본인이 참여 중인 방인지 검증
        if (!chatRoom.getParticipants().contains(callerEmail)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        var cutoff = chatRoom.getHistoryCutoffs().get(callerEmail);
        var messages = cutoff == null ? chatMessageRepository.findByChatRoomIdOrderByCreatedAtAsc(chatRoomId)
                : chatMessageRepository.findByChatRoomIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc(chatRoomId, cutoff);
        return messages.stream()
                .map(ChatMessageResponseDto::fromEntity)
                .collect(Collectors.toList());
    }
}
