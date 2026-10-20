package com.haazy.org.backend.ai.service;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class AiPostDraftService {
    private final ImagePreprocessor images;
    private final PhotoDraftAiClient client;
    private final AiRequestLimiter limiter;

    public DraftResponse generate(Long userId, MultipartFile image, PostType postType, String context) {
        if (userId == null || postType == null || context == null || context.length() > 1000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        if (!client.isConfigured()) throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        try (var permit = limiter.acquire(userId)) {
            var prepared = images.prepare(image);
            return client.generate(prepared, postType, context.strip());
        }
    }
}
