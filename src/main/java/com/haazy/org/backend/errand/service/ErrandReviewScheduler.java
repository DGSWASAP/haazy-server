package com.haazy.org.backend.errand.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
@ConditionalOnProperty(name="app.errands.review-scan-enabled",havingValue="true",matchIfMissing=true)
public class ErrandReviewScheduler {
    private final ErrandReviewScanner scanner;
    @Scheduled(fixedDelayString="${app.errands.review-scan-delay-ms:60000}",initialDelayString="${app.errands.review-scan-initial-delay-ms:60000}")
    public void scan() {scanner.scanDue();}
}
