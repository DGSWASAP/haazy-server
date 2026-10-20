package com.haazy.org.backend.ai.service;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AiPostDraftService {
    // A retry may take another 45 seconds; keep it within the browser's 65-second wait.
    private static final long LANGUAGE_RETRY_WINDOW_NANOS = Duration.ofSeconds(10).toNanos();
    private final ImagePreprocessor images;
    private final PhotoDraftClient client;
    private final AiRequestLimiter limiter;

    public AiPostDraftService(ImagePreprocessor images,
            @Qualifier("activePhotoDraftAiClient") PhotoDraftClient client, AiRequestLimiter limiter) {
        this.images = images;
        this.client = client;
        this.limiter = limiter;
    }

    public DraftResponse generate(Long userId, MultipartFile image, PostType postType, String context) {
        if (userId == null || postType == null || context == null || context.length() > 1000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        if (!client.isConfigured()) throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        try (var permit = limiter.acquire(userId)) {
            long started = System.nanoTime();
            var prepared = images.prepare(image);
            String memo = context.strip();
            try {
                return client.generate(prepared, postType, memo);
            } catch (PhotoDraftContent.NonKoreanDraftException exception) {
                if (System.nanoTime() - started >= LANGUAGE_RETRY_WINDOW_NANOS) throw exception;
                return client.generate(prepared, postType, memo);
            }
        }
    }
}
