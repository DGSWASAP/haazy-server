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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatRoomService {

    private static final int MAX_PARTICIPANTS = 20;
    private static final int MAX_EMAIL_LENGTH = 254;
    private static final int MAX_NAME_LENGTH = 100;

    private final ChatRoomRepository chatRoomRepository;
    private final UserRepository users;

    /**
     * 채팅방 생성.
     * 1:1 채팅인 경우 이미 두 유저 간 채팅방이 있으면 기존 방을 반환한다.
     * 요청자(callerEmail)가 participants에 없으면 자동으로 추가한다.
     * 요청자 외 참여자가 최소 1명 있어야 하며, 모든 참여자는 실존하는 사용자여야 한다.
     */
    @Transactional
    public ChatRoomDto.Response createRoom(ChatRoomDto.CreateRequest request, String callerEmail) {
        String name = sanitizeRoomName(request.name());

        // 이메일은 항상 정규화해서 저장/비교한다. (대소문자·공백 차이로 같은 사람이 중복 참여하는 것을 막는다.)
        Set<String> others = new LinkedHashSet<>();
        if (request.participants() != null) {
            for (String participant : request.participants()) {
                if (participant == null || participant.isBlank() || participant.length() > MAX_EMAIL_LENGTH) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED);
                }
                String email = EmailNormalizer.normalize(participant);
                if (!email.equals(callerEmail)) {
                    others.add(email);
                }
            }
        }
        // 나 홀로 방 금지
        if (others.isEmpty() || others.size() + 1 > MAX_PARTICIPANTS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        // 존재하지 않는 계정(유령 참여자) 금지.
        // 1:1 방은 두 사용자의 행을 id 순서로 잠근 채 확인한다. 이 잠금이 이 트랜잭션의 첫 DB 조회여야
        // (REPEATABLE READ 스냅샷이 잠금 이후에 만들어져) 먼저 커밋된 같은 방을 볼 수 있다.
        if (others.size() == 1) {
            Set<String> lockTargets = new LinkedHashSet<>(others);
            lockTargets.add(callerEmail);
            Set<String> found = users.findAllByEmailInForUpdate(lockTargets).stream()
                    .map(user -> user.getEmail())
                    .collect(Collectors.toSet());
            if (!found.containsAll(others)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED);
            }
        } else if (!new HashSet<>(users.findExistingEmails(others)).containsAll(others)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }

        Set<String> participants = new HashSet<>(others);
        participants.add(callerEmail);

        // 참여자가 정확히 2명이면 기존 1:1 채팅방 재사용
        if (participants.size() == 2) {
            String other = others.iterator().next();
            return chatRoomRepository.findDirectRoom(callerEmail, other)
                    .map(ChatRoomDto.Response::fromEntity)
                    .orElseGet(() -> ChatRoomDto.Response.fromEntity(saveNewRoom(name, participants, callerEmail)));
        }
        return ChatRoomDto.Response.fromEntity(saveNewRoom(name, participants, callerEmail));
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
     * 채팅방 참여자 추가 — 방을 만든 사용자만 가능. (1:1 방에 초대하면 그룹 방이 된다.)
     * 생성자 정보가 없는 기존(레거시) 방은 현재 참여자 누구나 초대할 수 있고,
     * 처음 초대한 참여자가 생성자로 기록된다.
     */
    @Transactional
    public ChatRoomDto.Response addParticipant(Long chatRoomId, String username, String callerEmail) {
        ChatRoom chatRoom = chatRoomRepository.findByIdForUpdate(chatRoomId)
                .orElseThrow(() -> new ChatRoomNotFoundException(chatRoomId));

        boolean legacyRoom = chatRoom.getCreatorEmail() == null;
        boolean allowed = legacyRoom
                ? chatRoom.getParticipants().contains(callerEmail)
                : callerEmail.equals(chatRoom.getCreatorEmail());
        if (!allowed) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        if (username == null || username.isBlank() || username.length() > MAX_EMAIL_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        String email = EmailNormalizer.normalize(username);
        if (!chatRoom.getParticipants().contains(email)) {
            if (chatRoom.getParticipants().size() >= MAX_PARTICIPANTS || !users.existsByEmail(email)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED);
            }
            chatRoom.addParticipant(email, LocalDateTime.now());
        }
        if (legacyRoom) {
            chatRoom.claimCreatorIfAbsent(callerEmail);
        }
        return ChatRoomDto.Response.fromEntity(chatRoom);
    }

    // ── private ──────────────────────────────────────────────────────────────

    /** 앞뒤 공백 제거 후 제어 문자·HTML 태그 문자·방향 조작 문자를 포함한 이름을 거부한다. */
    private static String sanitizeRoomName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.CHAT_ROOM_NAME_REQUIRED);
        }
        String name = raw.strip();
        if (name.length() > MAX_NAME_LENGTH || !ChatRoomDto.NAME_PATTERN.matcher(name).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        return name;
    }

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
