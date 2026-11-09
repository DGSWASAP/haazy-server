package com.haazy.org.backend.chat.security;

import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.security.AccessSessionValidator;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import io.jsonwebtoken.JwtException;
import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 채팅 STOMP 인바운드 채널 인증/인가.
 * <ul>
 *   <li>CONNECT: Authorization 헤더의 JWT를 검증하고 세션 Principal로 설정한다.</li>
 *   <li>SUBSCRIBE / SEND: 로그인(Principal) 필수, 채팅방 destination은 참여자만 허용한다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatChannelInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String ERROR_TOPIC = "/topic/chat.error";
    private static final Pattern SUBSCRIBE_ROOM = Pattern.compile("^/topic/chat\\.(\\d+)$");
    private static final Pattern SEND_ROOM = Pattern.compile("^/app/chat\\.(\\d+)$");

    private final JwtProvider jwtProvider;
    private final UserRepository userRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatSessionExpiry sessionExpiry;
    private final AccessSessionValidator accessSessions;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command) || StompCommand.STOMP.equals(command)) {
            StompUser user = authenticate(accessor);
            accessor.setUser(user);
            JwtPrincipal principal = new JwtPrincipal(user.id(), user.email(), null, user.sessionId());
            if (!accessSessions.isActive(principal)) {
                throw new MessagingException("유효하지 않은 토큰입니다.");
            }
            sessionExpiry.schedule(accessor.getSessionId(), user);
            if (accessor.getSessionId() != null && !isCurrent(user, principal)) {
                throw new MessagingException("유효하지 않은 토큰입니다.");
            }
            return message;
        }
        if (StompCommand.DISCONNECT.equals(command)) {
            return message;
        }

        // CONNECT 이후의 모든 프레임은 인증된 세션이어야 한다.
        if (!(accessor.getUser() instanceof StompUser user)) {
            throw new MessagingException("로그인이 필요합니다.");
        }

        if (!user.expiresAt().isAfter(Instant.now())) {
            throw new MessagingException("인증이 만료되었습니다.");
        }
        if ((StompCommand.SUBSCRIBE.equals(command) || StompCommand.SEND.equals(command))
                && !isCurrent(user, new JwtPrincipal(user.id(), user.email(), null, user.sessionId()))) {
            throw new MessagingException("유효하지 않은 토큰입니다.");
        }
        if (StompCommand.SUBSCRIBE.equals(command)) {
            authorizeSubscribe(accessor.getDestination(), user);
        } else if (StompCommand.SEND.equals(command)) {
            authorizeSend(accessor.getDestination(), user);
        }
        return message;
    }

    private boolean isCurrent(StompUser user, JwtPrincipal principal) {
        return userRepository.existsByIdAndSecurityVersion(user.id(), user.securityVersion())
                && accessSessions.isActive(principal);
    }

    private StompUser authenticate(StompHeaderAccessor accessor) {
        String authorization = accessor.getFirstNativeHeader("Authorization");
        if (!StringUtils.hasText(authorization) || !authorization.startsWith(BEARER_PREFIX)) {
            throw new MessagingException("로그인이 필요합니다.");
        }
        String token = authorization.substring(BEARER_PREFIX.length()).trim();
        try {
            var claims = jwtProvider.parseClaims(token);
            JwtPrincipal tokenPrincipal = jwtProvider.getPrincipal(claims);
            User user = userRepository.findById(tokenPrincipal.id())
                    .orElseThrow(() -> new MessagingException("유효하지 않은 사용자입니다."));
            if (!tokenPrincipal.email().equalsIgnoreCase(user.getEmail()) || !jwtProvider.matchesSecurityVersion(claims, user)) {
                throw new MessagingException("유효하지 않은 토큰입니다.");
            }
            return new StompUser(user.getId(), user.getEmail(), claims.getExpiration().toInstant(),
                    user.getSecurityVersion(), tokenPrincipal.sessionId());
        } catch (JwtException | IllegalArgumentException e) {
            throw new MessagingException("유효하지 않은 토큰입니다.");
        }
    }

    private void authorizeSubscribe(String destination, StompUser user) {
        if (ERROR_TOPIC.equals(destination)) {
            return;
        }
        Matcher matcher = destination == null ? null : SUBSCRIBE_ROOM.matcher(destination);
        if (matcher == null || !matcher.matches()) {
            throw new MessagingException("구독할 수 없는 경로입니다.");
        }
        requireParticipant(parseRoomId(matcher), user);
    }

    private void authorizeSend(String destination, StompUser user) {
        Matcher matcher = destination == null ? null : SEND_ROOM.matcher(destination);
        if (matcher == null || !matcher.matches()) {
            throw new MessagingException("전송할 수 없는 경로입니다.");
        }
        requireParticipant(parseRoomId(matcher), user);
    }

    private Long parseRoomId(Matcher matcher) {
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException e) {
            throw new MessagingException("잘못된 채팅방 번호입니다.");
        }
    }

    private void requireParticipant(Long chatRoomId, StompUser user) {
        ChatRoom room = chatRoomRepository.findById(chatRoomId).orElse(null);
        // 방 존재 여부를 노출하지 않도록 없는 방과 비참여 방을 동일하게 거부한다.
        if (room == null || !room.getParticipants().contains(user.email())) {
            log.warn("채팅방 접근 거부: room={}, user={}", chatRoomId, user.email());
            throw new MessagingException("채팅방에 접근할 수 없습니다.");
        }
    }
}
