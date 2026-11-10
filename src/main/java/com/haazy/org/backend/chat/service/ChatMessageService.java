package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatMessageResponseDto;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatMessageService {

    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageRepository chatMessageRepository;

    public static final int DEFAULT_LIMIT = 500;
    public static final int MAX_LIMIT = 1000;

    /** 기존 호출 호환용: 최신 {@value #DEFAULT_LIMIT}건. */
    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> getMessages(Long chatRoomId, String callerEmail) {
        return getMessages(chatRoomId, callerEmail, null, null);
    }

    /**
     * 채팅방 메시지 히스토리 조회 (시간 오름차순 반환)
     * 본인이 참여 중인 방의 메시지만 조회 가능
     *
     * @param limit    가져올 최대 건수. 생략 시 {@value #DEFAULT_LIMIT}, 최대 {@value #MAX_LIMIT}
     * @param beforeId 이 id보다 오래된 메시지만 조회(이전 페이지 로딩용). 생략 시 가장 최신부터
     */
    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> getMessages(Long chatRoomId, String callerEmail, Integer limit, Long beforeId) {
        ChatRoom chatRoom = chatRoomRepository.findById(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));

        // 본인이 참여 중인 방인지 검증
        if (!chatRoom.getParticipants().contains(callerEmail)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        int size = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);
        Pageable page = PageRequest.of(0, size);
        var cutoff = chatRoom.getHistoryCutoffs().get(callerEmail);

        List<ChatMessage> newestFirst;
        if (cutoff == null) {
            newestFirst = beforeId == null
                    ? chatMessageRepository.findByChatRoomIdOrderByIdDesc(chatRoomId, page)
                    : chatMessageRepository.findByChatRoomIdAndIdLessThanOrderByIdDesc(chatRoomId, beforeId, page);
        } else {
            newestFirst = beforeId == null
                    ? chatMessageRepository.findByChatRoomIdAndCreatedAtGreaterThanOrderByIdDesc(chatRoomId, cutoff, page)
                    : chatMessageRepository.findByChatRoomIdAndIdLessThanAndCreatedAtGreaterThanOrderByIdDesc(
                            chatRoomId, beforeId, cutoff, page);
        }

        List<ChatMessageResponseDto> result = newestFirst.stream()
                .map(ChatMessageResponseDto::fromEntity)
                .collect(Collectors.toCollection(ArrayList::new));
        Collections.reverse(result);
        return result;
    }
}
