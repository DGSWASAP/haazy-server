package com.haazy.org.backend.chat.security;

import com.haazy.org.backend.security.RefreshSessionRevoked;
import com.haazy.org.backend.security.UserSecurityChanged;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

@Slf4j
@Component
public class ChatSessionExpiry implements WebSocketHandlerDecoratorFactory {

    private final Semaphore pendingConnections = new Semaphore(200);
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    private final ScheduledThreadPoolExecutor scheduler = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "chat-session-expiry");
        thread.setDaemon(true);
        return thread;
    });

    public ChatSessionExpiry() {
        scheduler.setRemoveOnCancelPolicy(true);
    }

    @Override
    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                if (!pendingConnections.tryAcquire()) {
                    close(session, "Too many pending connections");
                    return;
                }
                sessions.compute(session.getId(), (id, current) -> {
                    var deadline = scheduler.schedule(() -> closeIfCurrent(id, null, "Authentication timed out"),
                            10, TimeUnit.SECONDS);
                    return new Session(session, null, deadline);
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

    public void schedule(String sessionId, StompUser user) {
        if (sessionId == null) {
            return;
        }
        sessions.computeIfPresent(sessionId, (id, previous) -> {
            previous.expiry().cancel(false);
            if (previous.user() == null) {
                pendingConnections.release();
            }
            long delay = Math.max(0, Duration.between(Instant.now(), user.expiresAt()).toNanos());
            var expiry = scheduler.schedule(() -> closeIfCurrent(id, user, "Token expired"), delay, TimeUnit.NANOSECONDS);
            return new Session(previous.socket(), user, expiry);
        });
    }

    @TransactionalEventListener
    public void closeAfterSecurityChange(UserSecurityChanged event) {
        scheduler.execute(() -> sessions.values().forEach(session -> {
            if (session.user() != null && event.userId().equals(session.user().id())
                    && session.user().securityVersion() < event.securityVersion()) {
                close(session.socket(), "Account security changed");
            }
        }));
    }

    @TransactionalEventListener
    public void closeAfterLogout(RefreshSessionRevoked event) {
        scheduler.execute(() -> sessions.values().forEach(session -> {
            if (session.user() != null && event.sessionId().equals(session.user().sessionId())) {
                close(session.socket(), "Session revoked");
            }
        }));
    }

    private void closeIfCurrent(String id, StompUser user, String reason) {
        // Wait for schedule() to publish the new state even if the deadline has already passed.
        Session session = sessions.computeIfPresent(id, (key, current) -> current);
        if (session != null && session.user() == user) {
            close(session.socket(), reason);
        }
    }

    private void forget(String sessionId) {
        Session removed = sessions.remove(sessionId);
        if (removed != null) {
            removed.expiry().cancel(false);
            if (removed.user() == null) {
                pendingConnections.release();
            }
        }
    }

    private void close(WebSocketSession session, String reason) {
        try {
            session.close(CloseStatus.POLICY_VIOLATION.withReason(reason));
        } catch (IOException exception) {
            log.warn("Failed to close chat session {}", session.getId(), exception);
        }
    }

    @PreDestroy
    void shutdown() {
        scheduler.shutdownNow();
    }

    private record Session(WebSocketSession socket, StompUser user, ScheduledFuture<?> expiry) {
    }
}
