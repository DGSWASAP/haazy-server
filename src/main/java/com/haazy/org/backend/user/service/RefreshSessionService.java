package com.haazy.org.backend.user.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.security.RefreshSessionRevoked;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.entity.ConsumedRefreshToken;
import com.haazy.org.backend.user.entity.RefreshSession;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefreshSessionService {

    private static final int MAX_ACTIVE_SESSIONS = 5;
    private static final Duration VALIDITY = Duration.ofDays(30);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshSessionRepository sessions;
    private final UserRepository users;
    private final JwtProvider jwtProvider;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher events;

    @Transactional
    public TokenResponse issue(User user) {
        // Lock the account to serialize logins and reject credentials invalidated during login.
        User current = users.findByIdAndSecurityVersionForUpdate(user.getId(), user.getSecurityVersion())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));
        Instant now = Instant.now();
        var active = sessions.findByUser_IdAndSecurityVersionAndExpiresAtAfterOrderByIdAsc(
                current.getId(), current.getSecurityVersion(), now);
        int remove = active.size() - MAX_ACTIVE_SESSIONS + 1;
        for (int index = 0; index < remove; index++) {
            deleteSession(active.get(index));
        }

        String token = generateToken();
        RefreshSession session = sessions.save(new RefreshSession(current, hash(token), now.plus(VALIDITY)));
        return response(session, token);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public TokenResponse refresh(String token) {
        String tokenHash = hash(token);
        RefreshSession session = sessions.findByTokenHash(tokenHash).orElse(null);
        if (session == null || !session.getTokenHash().equals(tokenHash)) {
            revokeConsumedToken(tokenHash);
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        Instant now = Instant.now();
        if (!session.getExpiresAt().isAfter(now)
                || session.getUser().isWithdrawn()
                || session.getSecurityVersion() != session.getUser().getSecurityVersion()) {
            deleteSession(session);
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        String replacement = generateToken();
        entityManager.persist(new ConsumedRefreshToken(tokenHash, session));
        session.rotate(hash(replacement), now.plus(VALIDITY));
        return response(session, replacement);
    }

    @Transactional
    public void revoke(String token) {
        String tokenHash = hash(token);
        sessions.findByTokenHash(tokenHash)
                .filter(session -> session.getTokenHash().equals(tokenHash))
                .ifPresentOrElse(this::deleteSession, () -> revokeConsumedToken(tokenHash));
    }

    @Transactional
    public void revokeCurrent(JwtPrincipal principal) {
        if (principal.sessionId() == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        sessions.findByIdForUpdate(principal.sessionId())
                .filter(session -> principal.id().equals(session.getUser().getId()))
                .ifPresent(this::deleteSession);
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    @Transactional
    public void purgeExpiredSessions() {
        Instant now = Instant.now();
        sessions.deleteExpiredOrInvalidated(now);
        entityManager.createQuery("delete from ConsumedRefreshToken token where token.expiresAt <= :now")
                .setParameter("now", now)
                .executeUpdate();
    }

    private TokenResponse response(RefreshSession session, String token) {
        return new TokenResponse(jwtProvider.createAccessToken(session.getUser(), session.getId()),
                "Bearer", jwtProvider.getAccessTokenExpirationSeconds(), token);
    }

    private void revokeConsumedToken(String tokenHash) {
        sessions.findSessionIdByConsumedHash(tokenHash, Instant.now())
                .flatMap(sessions::findByIdForUpdate)
                .ifPresent(this::deleteSession);
    }

    private void deleteSession(RefreshSession session) {
        sessions.delete(session);
        events.publishEvent(new RefreshSessionRevoked(session.getId()));
    }

    private static String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
