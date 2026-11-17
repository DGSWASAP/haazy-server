package com.haazy.org.backend.chat.security;

import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.security.AccessSessionValidator;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.security.SharedRequestLimiter;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import io.jsonwebtoken.JwtException;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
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
 *   <li>SEND: 사용자별 전송 속도를 제한한다. 한도를 넘으면 DB를 조회하기 전에 거부한다.</li>
 * </ul>
 */
@Slf4j
@Component
public class ChatChannelInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";
    /** 사용자별 오류 큐. 서버가 본인에게만 보내므로 로그인한 사용자라면 구독해도 안전하다. */
    private static final String USER_ERROR_QUEUE = "/user/queue/chat.error";
    private static final Pattern SUBSCRIBE_ROOM = Pattern.compile("^/topic/chat\\.(\\d+)(?:\\.reads)?$");
    private static final Pattern SEND_ROOM = Pattern.compile("^/app/chat\\.(\\d+)$");

    /** 참여자는 제거되지 않으므로 "참여 중" 확인 결과만 짧게 캐시해 프레임마다 DB를 조회하지 않는다. */
    private static final long MEMBERSHIP_TTL_NANOS = 30L * 1_000_000_000L;
    private static final int MEMBERSHIP_CACHE_LIMIT = 50_000;
    private static final long CURRENT_TTL_NANOS = 5L * 1_000_000_000L;
    private static final int CACHE_LIMIT = 50_000;

    private final JwtProvider jwtProvider;
    private final UserRepository userRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatSessionExpiry sessionExpiry;
    private final AccessSessionValidator accessSessions;
    private final ChatSendLimiter sendLimiter;
    private final ChatRateLimiter subscribeLimiter;
    private final ConcurrentHashMap<StompUser, Long> currentCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> membershipCache = new ConcurrentHashMap<>();

    public ChatChannelInterceptor(JwtProvider jwtProvider,
                                  UserRepository userRepository,
                                  ChatRoomRepository chatRoomRepository,
                                  ChatSessionExpiry sessionExpiry,
                                  AccessSessionValidator accessSessions) {
        this(jwtProvider, userRepository, chatRoomRepository, sessionExpiry, accessSessions, 5, 10);
    }

    public ChatChannelInterceptor(JwtProvider jwtProvider,
                                  UserRepository userRepository,
                                  ChatRoomRepository chatRoomRepository,
                                  ChatSessionExpiry sessionExpiry,
                                  AccessSessionValidator accessSessions,
                                  double sendPerSecond, int sendBurst) {
        this(jwtProvider, userRepository, chatRoomRepository, sessionExpiry, accessSessions,
                new ChatSendLimiter(null, sendPerSecond, sendBurst), null);
    }

    @Autowired
    public ChatChannelInterceptor(JwtProvider jwtProvider, UserRepository userRepository,
                                  ChatRoomRepository chatRoomRepository, ChatSessionExpiry sessionExpiry,
                                  AccessSessionValidator accessSessions, ChatSendLimiter sendLimiter,
                                  SharedRequestLimiter shared) {
        this.jwtProvider = jwtProvider;
        this.userRepository = userRepository;
        this.chatRoomRepository = chatRoomRepository;
        this.sessionExpiry = sessionExpiry;
        this.accessSessions = accessSessions;
        this.sendLimiter = sendLimiter;
        this.subscribeLimiter = new ChatRateLimiter(20, 60, shared, "chat.subscribe");
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command) || StompCommand.STOMP.equals(command)) {
            return connect(message, accessor);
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
        if (accessor.getSessionId() != null && !sessionExpiry.canExchange(accessor.getSessionId())) {
            throw new MessagingException("인증 상태를 확인할 수 없습니다. 다시 연결해 주세요.");
        }
        if (StompCommand.SUBSCRIBE.equals(command)) {
            if (!subscribeLimiter.tryAcquire(user.id())) {
                throw new MessagingException("구독 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.");
            }
            requireCurrent(user);
            authorizeSubscribe(accessor.getDestination(), user);
        } else if (StompCommand.SEND.equals(command)) {
            // 속도 제한을 DB 조회보다 먼저 확인해 과다 전송이 커넥션 풀을 소모하지 못하게 한다.
            if (!sendLimiter.tryAcquire(user.id())) {
                // Rejected ordered frames must not leave an authenticated socket silently stalled.
                if(accessor.getSessionId()!=null)sessionExpiry.closeSocket(accessor.getSessionId(),"Chat rate exceeded");
                throw new MessagingException("메시지를 너무 빠르게 보내고 있습니다. 잠시 후 다시 시도해 주세요.");
            }
            requireCurrent(user);
            authorizeSend(accessor.getDestination(), user);
        }
        return message;
    }

    /**
     * 프레임 단위 세션 유효성 확인(로그아웃·비밀번호 변경·삭제 반영).
     * 매 프레임마다 DB 2회를 조회하면 메시지 폭주 시 커넥션 풀이 고갈되므로, 통과 결과를 짧게(5초) 캐시한다.
     * 같은 인스턴스의 폐기 이벤트는 소켓을 즉시 끊고, 다른 인스턴스의 폐기는 이 TTL과 주기적 재검증으로 반영된다.
     */
    private void requireCurrent(StompUser user) {
        long now = System.nanoTime();
        Long checkedAt = currentCache.get(user);
        if (checkedAt != null && now - checkedAt < CURRENT_TTL_NANOS) {
            return;
        }
        if (!isCurrent(user, new JwtPrincipal(user.id(), user.email(), null, user.sessionId()))) {
            currentCache.remove(user);
            throw new MessagingException("유효하지 않은 토큰입니다.");
        }
        putBounded(currentCache, user, now, CURRENT_TTL_NANOS, CACHE_LIMIT);
    }

    private boolean isCurrent(StompUser user, JwtPrincipal principal) {
        return userRepository.existsByIdAndSecurityVersion(user.id(), user.securityVersion())
                && accessSessions.isActive(principal);
    }

    private Message<?> connect(Message<?> message, StompHeaderAccessor accessor) {
        // 이미 인증된 소켓이 다른 토큰으로 CONNECT를 다시 보내면, 세션 Principal은 그대로인데
        // 만료 시각/폐기 대상만 새 토큰 기준으로 바뀌어 원래 세션의 만료·폐기를 우회할 수 있다.
        if (accessor.getUser() instanceof StompUser) {
            throw new MessagingException("이미 인증된 연결입니다.");
        }
        StompUser user = authenticate(accessor);
        JwtPrincipal principal = new JwtPrincipal(user.id(), user.email(), null, user.sessionId());
        if (!accessSessions.isActive(principal)) {
            throw new MessagingException("유효하지 않은 토큰입니다.");
        }
        accessor.setUser(user);

        String socketId = accessor.getSessionId();
        sessionExpiry.schedule(socketId, user);
        // schedule() 이후에 다시 확인해, 검증과 등록 사이에 일어난 로그아웃/비밀번호 변경을 놓치지 않는다.
        if (socketId != null && !isCurrent(user, principal)) {
            // 이미 인증 상태로 등록된 소켓이므로 인증 타임아웃에 기대지 않고 바로 끊는다.
            sessionExpiry.closeSocket(socketId, "Session revoked");
            throw new MessagingException("유효하지 않은 토큰입니다.");
        }
        return message;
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
        if (USER_ERROR_QUEUE.equals(destination) || "/user/queue/chat.errors".equals(destination)
                || "/user/queue/chat.acks".equals(destination)) {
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
        String cacheKey = chatRoomId + ":" + user.id();
        long now = System.nanoTime();
        Long cachedUntil = membershipCache.get(cacheKey);
        if (cachedUntil != null && now - cachedUntil < MEMBERSHIP_TTL_NANOS) {
            return;
        }

        // 방 전체(참여자 컬렉션 포함)를 불러오지 않고 참여 여부만 한 번의 가벼운 쿼리로 확인한다.
        if (!chatRoomRepository.hasMember(chatRoomId, user.id())) {
            membershipCache.remove(cacheKey);
            // 방 존재 여부를 노출하지 않도록 없는 방과 비참여 방을 동일하게 거부한다.
            log.warn("채팅방 접근 거부: room={}, userId={}", chatRoomId, user.id());
            throw new MessagingException("채팅방에 접근할 수 없습니다.");
        }
        putBounded(membershipCache, cacheKey, now, MEMBERSHIP_TTL_NANOS, MEMBERSHIP_CACHE_LIMIT);
    }

    /**
     * 확인 시각을 캐시에 넣는다. 한도에 닿으면 만료된 항목만 먼저 지워, 유효한 항목까지 한꺼번에 사라져
     * 모든 활성 사용자의 다음 프레임이 동시에 DB를 조회하는 일을 피한다.
     * 유효한 항목만으로 가득 찬 경우에만 전부 비워 메모리 상한을 지킨다.
     */
    static <K> void putBounded(ConcurrentHashMap<K, Long> cache, K key, long now, long ttlNanos, int limit) {
        // Refreshing an existing entry does not grow the cache, so it must not trigger a prune or clear.
        if (!cache.containsKey(key) && cache.size() >= limit) {
            cache.values().removeIf(checkedAt -> now - checkedAt >= ttlNanos);
            if (cache.size() >= limit) {
                cache.clear();
            }
        }
        cache.put(key, now);
    }
}
