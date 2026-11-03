package com.haazy.org.backend.user.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.entity.RefreshSession;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefreshSessionService {

    private static final Duration VALIDITY = Duration.ofDays(30);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshSessionRepository sessions;
    private final JwtProvider jwtProvider;

    @Transactional
    public String issue(User user) {
        Instant now = Instant.now();
        String token = generateToken();
        sessions.save(new RefreshSession(user, hash(token), now.plus(VALIDITY)));
        return token;
    }

    @Transactional
    public TokenResponse refresh(String token) {
        String tokenHash = hash(token);
        RefreshSession session = sessions.findByTokenHash(tokenHash)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));
        Instant now = Instant.now();
        if (!session.getTokenHash().equals(tokenHash) || !session.getExpiresAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        String replacement = generateToken();
        session.rotate(hash(replacement), now.plus(VALIDITY));
        return new TokenResponse(jwtProvider.createAccessToken(session.getUser()),
                "Bearer", jwtProvider.getAccessTokenExpirationSeconds(), replacement);
    }

    @Transactional
    public void revoke(String token) {
        String tokenHash = hash(token);
        sessions.findByTokenHash(tokenHash)
                .filter(session -> session.getTokenHash().equals(tokenHash))
                .ifPresent(sessions::delete);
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
