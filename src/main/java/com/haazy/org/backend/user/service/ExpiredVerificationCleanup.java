package com.haazy.org.backend.user.service;

import com.haazy.org.backend.user.repository.EmailVerificationRepository;
import com.haazy.org.backend.user.repository.PasswordResetCodeRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ExpiredVerificationCleanup {
    private static final Duration GRACE = Duration.ofDays(1);
    private static final PageRequest BATCH = PageRequest.of(0, 100);

    private final EmailVerificationRepository signup;
    private final PasswordResetCodeRepository resets;
    private final Clock clock;

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void purge() {
        var cutoff = clock.instant().minus(GRACE);
        // Signup uses the JVM's local time at issuance. Reset codes use an Instant.
        var localCutoff = LocalDateTime.ofInstant(cutoff, ZoneId.systemDefault());
        var sentBefore = localCutoff.minusSeconds(EmailVerificationService.RESEND_SECONDS);

        // The IDs are only candidates. Each delete rechecks expiry after concurrent renewals.
        var signupIds = signup.expiredIds(localCutoff, sentBefore, BATCH);
        if (!signupIds.isEmpty()) signup.deleteStillExpired(signupIds, localCutoff, sentBefore);
        var resetIds = resets.expiredUserIds(cutoff, BATCH);
        if (!resetIds.isEmpty()) resets.deleteStillExpired(resetIds, cutoff);
    }
}
