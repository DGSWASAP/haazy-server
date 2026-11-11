package com.haazy.org.backend.chat.security;

import com.haazy.org.backend.security.RefreshSessionRevoked;
import com.haazy.org.backend.security.UserSecurityChanged;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

/**
 * 채팅 WebSocket 세션의 수명 관리.
 * <ul>
 *   <li>CONNECT 전(미인증) 소켓은 10초 안에 인증하지 않으면 끊는다. 점유 슬롯은 전역 + IP별로 제한한다.</li>
 *   <li>인증된 소켓은 토큰 만료 시각에 끊는다.</li>
 *   <li>같은 인스턴스에서 발생한 로그아웃/비밀번호 변경/사용자 삭제 이벤트는 즉시 반영한다.</li>
 *   <li>다른 인스턴스에서 발생한 변경은 DB를 주기적으로 배치 조회(재검증)해서 반영한다.</li>
 * </ul>
 */
@Slf4j
@Component
public class ChatSessionExpiry implements WebSocketHandlerDecoratorFactory {

    private static final int SCHEDULER_THREADS = 2;
    private static final long VALIDATION_LEASE_NANOS = TimeUnit.SECONDS.toNanos(1);
    private static final int DEFAULT_MAX_PENDING_TOTAL = 2000;
    private static final int DEFAULT_MAX_PENDING_PER_IP = 10;

    private final ChatSessionStateChecker stateChecker;
    private final Set<String> trustedProxies;
    private final int maxPendingTotal;
    private final int maxPendingPerIp;

    private final AtomicInteger pendingTotal = new AtomicInteger();
    private final ConcurrentHashMap<String, Integer> pendingByIp = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    /** userId -> 소켓 id. 이벤트 처리 시 전체 세션을 순회하지 않기 위한 인덱스. */
    private final ConcurrentHashMap<Long, Set<String>> socketsByUser = new ConcurrentHashMap<>();
    /** refresh session id -> 소켓 id */
    private final ConcurrentHashMap<Long, Set<String>> socketsByRefreshSession = new ConcurrentHashMap<>();

    private final ScheduledThreadPoolExecutor scheduler;
    private final ScheduledThreadPoolExecutor validationScheduler = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().daemon().name("chat-state-check-", 0).factory());
    private final ExecutorService closures = Executors.newVirtualThreadPerTaskExecutor();

    /** 테스트/단독 사용용: 주기적 DB 재검증 없이 동작한다. */
    public ChatSessionExpiry() {
        this(null, 0, DEFAULT_MAX_PENDING_TOTAL, DEFAULT_MAX_PENDING_PER_IP, "");
    }

    @Autowired
    public ChatSessionExpiry(
            ChatSessionStateChecker stateChecker,
            @Value("${chat.websocket.revalidate-interval-ms:500}") long revalidateIntervalMs,
            @Value("${chat.websocket.max-pending-total:2000}") int maxPendingTotal,
            @Value("${chat.websocket.max-pending-per-ip:10}") int maxPendingPerIp,
            @Value("${app.auth.trusted-proxy:}") String trustedProxy) {
        this.stateChecker = stateChecker;
        this.maxPendingTotal = Math.max(1, maxPendingTotal);
        this.maxPendingPerIp = Math.max(1, maxPendingPerIp);
        // AuthRequestLimiter와 같은 설정(app.auth.trusted-proxy, 쉼표 구분 다중 값)을 사용한다.
        this.trustedProxies = trustedProxy == null ? Set.of() : java.util.Arrays.stream(trustedProxy.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).collect(java.util.stream.Collectors.toSet());

        AtomicInteger threadNumber = new AtomicInteger();
        this.scheduler = new ScheduledThreadPoolExecutor(SCHEDULER_THREADS, task -> {
            Thread thread = new Thread(task, "chat-session-expiry-" + threadNumber.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        this.scheduler.setRemoveOnCancelPolicy(true);

        if (stateChecker != null && revalidateIntervalMs > 0) {
            long interval = Math.min(500, revalidateIntervalMs);
            validationScheduler.scheduleWithFixedDelay(this::revalidate, interval, interval, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                String address = clientAddress(session);
                if (!tryAcquirePending(address)) {
                    close(session, "Too many pending connections");
                    return;
                }
                sessions.compute(session.getId(), (id, current) -> {
                    var deadline = scheduler.schedule(() -> closeIfCurrent(id, null, "Authentication timed out"),
                            10, TimeUnit.SECONDS);
                    return new Session(session, null, deadline, address, new AtomicLong());
                });
                try {
                    super.afterConnectionEstablished(session);
                } catch (Exception exception) {
                    forget(session.getId());
                    throw exception;
                }
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
                forget(session.getId());
                super.afterConnectionClosed(session, status);
            }
        };
    }

    /** CONNECT 인증이 끝난 소켓을 인증 상태로 전환하고 토큰 만료 시각에 끊도록 예약한다. */
    public void schedule(String sessionId, StompUser user) {
        if (sessionId == null) {
            return;
        }
        sessions.computeIfPresent(sessionId, (id, previous) -> {
            previous.expiry().cancel(false);
            if (previous.user() == null) {
                releasePending(previous.address());
            } else {
                unindex(id, previous.user());
            }
            long delay = Math.max(0, Duration.between(Instant.now(), user.expiresAt()).toNanos());
            var expiry = scheduler.schedule(() -> closeIfCurrent(id, user, "Token expired"), delay, TimeUnit.NANOSECONDS);
            index(id, user);
            return new Session(previous.socket(), user, expiry, previous.address(), new AtomicLong(System.nanoTime()));
        });
    }

    /** 소켓 id로 해당 연결을 즉시 끊는다. 이미 닫혔다면 아무 일도 하지 않는다. */
    public void closeSocket(String socketId, String reason) {
        Session session = sessions.get(socketId);
        if (session != null && sessions.remove(socketId, session)) {
            cleanup(socketId, session);
            close(session.socket(), reason);
        }
    }

    /** Used on inbound frames and immediately before outbound payload delivery, including queued messages. */
    public boolean canExchange(String socketId) {
        Session session = socketId == null ? null : sessions.get(socketId);
        if (session == null || session.user() == null) {
            return false;
        }
        if (!session.user().expiresAt().isAfter(Instant.now())) {
            closeSocket(socketId, "Token expired");
            return false;
        }
        if (stateChecker != null && System.nanoTime() - session.checkedAt().get() >= VALIDATION_LEASE_NANOS) {
            closeSocket(socketId, "Session validation unavailable");
            return false;
        }
        return true;
    }

    @TransactionalEventListener
    public void closeAfterSecurityChange(UserSecurityChanged event) {
        closeUserSockets(event.userId(),
                user -> user.securityVersion() < event.securityVersion(), "Account security changed");
    }

    @TransactionalEventListener
    public void closeAfterLogout(RefreshSessionRevoked event) {
        Set<String> ids = socketsByRefreshSession.get(event.sessionId());
        if (ids != null) {
            closeAll(ids, user -> event.sessionId().equals(user.sessionId()), "Session revoked");
        }
    }

    /** 다른 인스턴스에서 일어난 로그아웃/비밀번호 변경/삭제를 DB 기준으로 반영한다. */
    void revalidate() {
        List<Session> authenticated = sessions.values().stream()
                .filter(session -> session.user() != null).toList();
        if (authenticated.isEmpty()) {
            return;
        }
        long checkedAt = System.nanoTime();
        try {
            Set<StompUser> targets = new HashSet<>();
            authenticated.forEach(session -> targets.add(session.user()));

            Set<StompUser> revoked = stateChecker.findRevoked(targets);
            for (Session session : authenticated) {
                if (revoked.contains(session.user())) {
                    closeIfCurrent(session.socket().getId(), session.user(), "Session revoked");
                } else {
                    // Use query start time: slow/blocked DB reads must not renew a stale validation lease.
                    session.checkedAt().set(checkedAt);
                }
            }
        } catch (RuntimeException exception) {
            log.warn("Chat session revalidation failed", exception);
            authenticated.forEach(session -> closeIfCurrent(session.socket().getId(), session.user(),
                    "Session validation unavailable"));
        }
    }

    private void closeUserSockets(Long userId, Predicate<StompUser> filter, String reason) {
        Set<String> ids = socketsByUser.get(userId);
        if (ids != null) {
            closeAll(ids, filter, reason);
        }
    }

    private void closeAll(Set<String> socketIds, Predicate<StompUser> filter, String reason) {
        for (String socketId : List.copyOf(socketIds)) {
            Session session = sessions.get(socketId);
            if (session != null && session.user() != null && filter.test(session.user())) {
                closeSocket(socketId, reason);
            }
        }
    }

    private void closeIfCurrent(String id, StompUser user, String reason) {
        // Wait for schedule() to publish the new state even if the deadline has already passed.
        Session session = sessions.computeIfPresent(id, (key, current) -> current);
        if (session != null && session.user() == user && sessions.remove(id, session)) {
            cleanup(id, session);
            close(session.socket(), reason);
        }
    }

    private void forget(String sessionId) {
        Session removed = sessions.remove(sessionId);
        if (removed != null) {
            cleanup(sessionId, removed);
        }
    }

    private void cleanup(String id, Session removed) {
        removed.expiry().cancel(false);
        if (removed.user() == null) {
            releasePending(removed.address());
        } else {
            unindex(id, removed.user());
        }
    }

    // ── 미인증 소켓 점유 제한 ────────────────────────────────────────────────────

    private boolean tryAcquirePending(String address) {
        if (pendingTotal.incrementAndGet() > maxPendingTotal) {
            pendingTotal.decrementAndGet();
            return false;
        }
        boolean[] acquired = {false};
        pendingByIp.compute(address, (key, count) -> {
            int current = count == null ? 0 : count;
            if (current >= maxPendingPerIp) {
                return count;
            }
            acquired[0] = true;
            return current + 1;
        });
        if (!acquired[0]) {
            pendingTotal.decrementAndGet();
        }
        return acquired[0];
    }

    private void releasePending(String address) {
        pendingByIp.computeIfPresent(address, (key, count) -> count <= 1 ? null : count - 1);
        pendingTotal.decrementAndGet();
    }

    private String clientAddress(WebSocketSession session) {
        InetSocketAddress remote = session.getRemoteAddress();
        String peer = remote == null || remote.getAddress() == null ? "unknown" : remote.getAddress().getHostAddress();
        if (trustedProxies.contains(peer)) {
            HttpHeaders headers = session.getHandshakeHeaders();
            String forwarded = headers == null ? null : headers.getFirst("X-Real-IP");
            if (forwarded != null && forwarded.length() <= 45
                    && (forwarded.matches("[0-9.]+") && forwarded.contains(".")
                        || forwarded.matches("[0-9a-fA-F:.]+") && forwarded.contains(":"))) {
                try {
                    return InetAddress.getByName(forwarded).getHostAddress();
                } catch (UnknownHostException ignored) {
                    // 프록시가 유효한 주소 하나를 넘겨주지 않으면 peer 주소를 쓴다.
                }
            }
        }
        return peer;
    }

    // ── 인덱스 ───────────────────────────────────────────────────────────────────

    private void index(String socketId, StompUser user) {
        addTo(socketsByUser, user.id(), socketId);
        if (user.sessionId() != null) {
            addTo(socketsByRefreshSession, user.sessionId(), socketId);
        }
    }

    private void unindex(String socketId, StompUser user) {
        removeFrom(socketsByUser, user.id(), socketId);
        if (user.sessionId() != null) {
            removeFrom(socketsByRefreshSession, user.sessionId(), socketId);
        }
    }

    private static void addTo(ConcurrentHashMap<Long, Set<String>> index, Long key, String socketId) {
        index.compute(key, (k, set) -> {
            Set<String> target = set == null ? ConcurrentHashMap.newKeySet() : set;
            target.add(socketId);
            return target;
        });
    }

    private static void removeFrom(ConcurrentHashMap<Long, Set<String>> index, Long key, String socketId) {
        index.computeIfPresent(key, (k, set) -> {
            set.remove(socketId);
            return set.isEmpty() ? null : set;
        });
    }

    private void close(WebSocketSession session, String reason) {
        closures.execute(() -> {
            try {
                session.close(CloseStatus.POLICY_VIOLATION.withReason(reason));
            } catch (IOException exception) {
                log.warn("Failed to close chat session {}", session.getId(), exception);
            }
        });
    }

    @PreDestroy
    void shutdown() {
        scheduler.shutdownNow();
        validationScheduler.shutdownNow();
        closures.shutdownNow();
    }

    private record Session(WebSocketSession socket, StompUser user, ScheduledFuture<?> expiry, String address,
                           AtomicLong checkedAt) {
    }
}
