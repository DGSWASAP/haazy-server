package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.exception.ChatRoomNotFoundException;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.EmailNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatRoomService {

    private static final int MAX_PARTICIPANTS = 20;

    private final ChatRoomRepository chatRoomRepository;
    private final UserRepository users;

    /**
     * 채팅방 생성.
     * 1:1 채팅인 경우 이미 두 유저 간 채팅방이 있으면 기존 방을 반환한다.
     * 요청자(callerEmail)가 participants에 없으면 자동으로 추가한다.
     */
    @Transactional
    public ChatRoomDto.Response createRoom(ChatRoomDto.CreateRequest request, String callerEmail) {
        // 요청자가 participants에 없으면 자동 추가
        Set<String> participants = new HashSet<>(
                request.participants() != null ? request.participants() : Set.of()
        );
        participants.add(callerEmail);
        if (participants.size() > MAX_PARTICIPANTS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }

        // 참여자가 정확히 2명이면 기존 1:1 채팅방 재사용
        if (participants.size() == 2) {
            String[] users = participants.toArray(new String[0]);
            return chatRoomRepository.findDirectRoom(users[0], users[1])
                    .map(ChatRoomDto.Response::fromEntity)
                    .orElseGet(() -> ChatRoomDto.Response.fromEntity(saveNewRoom(request.name(), participants, callerEmail)));
        }
        return ChatRoomDto.Response.fromEntity(saveNewRoom(request.name(), participants, callerEmail));
    }

    /**
     * 채팅방 단건 조회 — 본인이 참여 중인 방만 조회 가능
     */
    @Transactional(readOnly = true)
    public ChatRoomDto.Response getRoom(Long chatRoomId, String callerEmail) {
        ChatRoom chatRoom = chatRoomRepository.findById(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));
        if (!chatRoom.getParticipants().contains(callerEmail)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return ChatRoomDto.Response.fromEntity(chatRoom);
    }

    /** 내가 참여 중인 채팅방 목록 */
    @Transactional(readOnly = true)
    public List<ChatRoomDto.Response> getMyRooms(String callerEmail) {
        return chatRoomRepository.findAllByParticipant(callerEmail)
                .stream()
                .map(ChatRoomDto.Response::fromEntity)
                .collect(Collectors.toList());
    }

    /**
     * 그룹 채팅방 참여자 추가 — 방을 만든 사용자만 가능
     */
    @Transactional
    public ChatRoomDto.Response addParticipant(Long chatRoomId, String username, String callerEmail) {
        ChatRoom chatRoom = chatRoomRepository.findByIdForUpdate(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));
        if (chatRoom.getParticipants().size() < 3 || !callerEmail.equals(chatRoom.getCreatorEmail())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (username == null || username.isBlank() || username.length() > 50) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        String email = EmailNormalizer.normalize(username);
        if (!chatRoom.getParticipants().contains(email)) {
            if (chatRoom.getParticipants().size() >= MAX_PARTICIPANTS || !users.existsByEmail(email)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED);
            }
            chatRoom.addParticipant(email, LocalDateTime.now());
        }
        return ChatRoomDto.Response.fromEntity(chatRoom);
    }

    // ── private ──────────────────────────────────────────────────────────────

    private ChatRoom saveNewRoom(String name, Set<String> participants, String creatorEmail) {
        ChatRoom chatRoom = ChatRoom.builder()
                .name(name)
                .participants(participants)
                .creatorEmail(creatorEmail)
                .createdAt(LocalDateTime.now())
                .build();
        return chatRoomRepository.save(chatRoom);
    }
}
