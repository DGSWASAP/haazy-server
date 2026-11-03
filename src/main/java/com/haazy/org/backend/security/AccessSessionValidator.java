package com.haazy.org.backend.security;

import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AccessSessionValidator {

    private final RefreshSessionRepository sessions;
    private final boolean acceptLegacyTokens;

    public AccessSessionValidator(RefreshSessionRepository sessions,
                                  @Value("${jwt.accept-legacy-tokens:false}") boolean acceptLegacyTokens) {
        this.sessions = sessions;
        this.acceptLegacyTokens = acceptLegacyTokens;
    }

    public boolean isActive(JwtPrincipal principal) {
        return principal.sessionId() == null ? acceptLegacyTokens
                : sessions.existsByIdAndUser_IdAndExpiresAtAfter(principal.sessionId(), principal.id(), Instant.now());
    }
}
