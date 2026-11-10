package com.haazy.org.backend.chat.security;

import com.haazy.org.backend.user.repository.RefreshSessionRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 사용자 수와 무관하게 조회 2종(사용자 보안 버전, 리프레시 세션)만 배치로 실행한다. */
@Component
@RequiredArgsConstructor
public class DbChatSessionStateChecker implements ChatSessionStateChecker {

    private static final int CHUNK_SIZE = 500;

    private final UserRepository users;
    private final RefreshSessionRepository refreshSessions;

    @Override
    public Set<StompUser> findRevoked(Collection<StompUser> targets) {
        if (targets.isEmpty()) {
            return Set.of();
        }

        Set<Long> userIds = new HashSet<>();
        Set<Long> sessionIds = new HashSet<>();
        for (StompUser target : targets) {
            userIds.add(target.id());
            if (target.sessionId() != null) {
                sessionIds.add(target.sessionId());
            }
        }

        Map<Long, Long> securityVersions = new HashMap<>();
        for (List<Long> chunk : chunks(userIds)) {
            for (Object[] row : users.findSecurityVersions(chunk)) {
                securityVersions.put((Long) row[0], ((Number) row[1]).longValue());
            }
        }

        Set<Long> activeSessions = new HashSet<>();
        Instant now = Instant.now();
        for (List<Long> chunk : chunks(sessionIds)) {
            activeSessions.addAll(refreshSessions.findActiveIds(chunk, now));
        }

        Set<StompUser> revoked = new HashSet<>();
        for (StompUser target : targets) {
            Long currentVersion = securityVersions.get(target.id());
            boolean userGone = currentVersion == null;
            boolean credentialsChanged = !userGone && currentVersion != target.securityVersion();
            // 레거시 토큰(sessionId 없음)은 세션 단위로 확인할 수 없으므로 사용자 상태만 본다.
            boolean sessionGone = target.sessionId() != null && !activeSessions.contains(target.sessionId());
            if (userGone || credentialsChanged || sessionGone) {
                revoked.add(target);
            }
        }
        return revoked;
    }

    private static List<List<Long>> chunks(Set<Long> ids) {
        List<List<Long>> chunks = new ArrayList<>();
        List<Long> all = new ArrayList<>(ids);
        for (int from = 0; from < all.size(); from += CHUNK_SIZE) {
            chunks.add(all.subList(from, Math.min(all.size(), from + CHUNK_SIZE)));
        }
        return chunks;
    }
}
