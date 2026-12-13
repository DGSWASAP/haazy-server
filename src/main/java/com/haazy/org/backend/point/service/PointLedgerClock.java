package com.haazy.org.backend.point.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** The ledger and the existing client response both store wall time without an offset. */
@Component
@RequiredArgsConstructor
class PointLedgerClock {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final Clock clock;

    LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), SEOUL).truncatedTo(ChronoUnit.MICROS);
    }
}
