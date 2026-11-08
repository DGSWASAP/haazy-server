package com.haazy.org.backend.ai.service;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.ImagePreprocessor.PreparedImage;

public interface PhotoDraftClient {
    boolean isConfigured();
    DraftResponse generate(PreparedImage image, PostType postType, String context);
}
