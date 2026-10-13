package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatRoomService {

    private final ChatRoomRepository chatRoomRepository;

    /**
     * 채팅방 생성.
     * 1:1 채팅인 경우 이미 두 유저 간 채팅방이 있으면 기존 방을 반환한다.
     */
    @Transactional
    public ChatRoomDto.Response createRoom(ChatRoomDto.CreateRequest request) {
        // 참여자가 정확히 2명이면 기존 1:1 채팅방 재사용
        if (request.participants() != null && request.participants().size() == 2) {
            String[] users = request.participants().toArray(new String[0]);
            return chatRoomRepository.findDirectRoom(users[0], users[1])
                    .map(ChatRoomDto.Response::fromEntity)
                    .orElseGet(() -> ChatRoomDto.Response.fromEntity(saveNewRoom(request)));
        }
        return ChatRoomDto.Response.fromEntity(saveNewRoom(request));
    }

    /** 채팅방 단건 조회 */
    @Transactional(readOnly = true)
    public ChatRoomDto.Response getRoom(Long chatRoomId) {
        ChatRoom chatRoom = chatRoomRepository.findById(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));
        return ChatRoomDto.Response.fromEntity(chatRoom);
    }

    /** 내가 참여 중인 채팅방 목록 */
    @Transactional(readOnly = true)
    public List<ChatRoomDto.Response> getMyRooms(String username) {
        return chatRoomRepository.findAllByParticipant(username)
                .stream()
                .map(ChatRoomDto.Response::fromEntity)
                .collect(Collectors.toList());
    }

    /** 채팅방에 참여자 추가 */
    @Transactional
    public ChatRoomDto.Response addParticipant(Long chatRoomId, String username) {
        ChatRoom chatRoom = chatRoomRepository.findById(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));
        chatRoom.addParticipant(username);
        return ChatRoomDto.Response.fromEntity(chatRoom);
    }

    // ── private ──────────────────────────────────────────────────────────────

    private ChatRoom saveNewRoom(ChatRoomDto.CreateRequest request) {
        ChatRoom chatRoom = ChatRoom.builder()
                .name(request.name())
                .participants(request.participants())
                .createdAt(LocalDateTime.now())
                .build();
        return chatRoomRepository.save(chatRoom);
    }
}
