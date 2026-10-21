package com.haazy.org.backend.ai.service;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.ImagePreprocessor.PreparedImage;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@Slf4j
public class PhotoDraftAiClient implements PhotoDraftClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;

    public PhotoDraftAiClient(@Qualifier("photoDraftRestClient") RestClient client, ObjectMapper mapper,
            @Value("${app.ai.api-key:}") String apiKey,
            @Value("${app.ai.model:gemini-3.5-flash-lite}") String model) {
        this.client = client;
        this.mapper = mapper;
        this.apiKey = apiKey.trim();
        this.model = model.trim();
    }

    @Override
    public boolean isConfigured() { return !apiKey.isBlank() && !model.isBlank(); }

    @Override
    public DraftResponse generate(PreparedImage image, PostType postType, String context) {
        if (!isConfigured()) throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        Map<String, Object> request = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", PhotoDraftContent.instructions(postType, context)))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(
                        Map.of("text", PhotoDraftContent.userMessage(postType, context)),
                        Map.of("inlineData", Map.of("mimeType", image.mimeType(), "data", image.base64()))))),
                "generationConfig", Map.of("maxOutputTokens", 4096,
                        "thinkingConfig", Map.of("thinkingLevel", "minimal")));
        try {
            JsonNode response = client.post().uri("/models/{model}:generateContent", model)
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(JsonNode.class);
            return parse(response);
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            log.warn("Photo draft provider returned HTTP {}", status);
            if (status == 429) throw new BusinessException(ErrorCode.AI_PROVIDER_RATE_LIMITED);
            if (status == 400 || status == 401 || status == 403 || status == 404) {
                throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
            }
            throw new BusinessException(ErrorCode.AI_PROVIDER_ERROR);
        } catch (ResourceAccessException exception) {
            log.warn("Photo draft provider connection failed ({})",
                    exception.getMostSpecificCause().getClass().getSimpleName());
            if (hasTimeoutCause(exception)) throw new BusinessException(ErrorCode.AI_TIMEOUT);
            throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        } catch (RestClientException | JacksonException exception) {
            if (hasTimeoutCause(exception)) {
                log.warn("Photo draft provider timed out while reading response");
                throw new BusinessException(ErrorCode.AI_TIMEOUT);
            }
            Throwable cause = exception;
            while (cause.getCause() != null) cause = cause.getCause();
            log.warn("Photo draft provider response could not be read ({})", cause.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.AI_INVALID_RESPONSE);
        }
    }

    private DraftResponse parse(JsonNode response) {
        if (response == null) throw invalidResponse("empty_response");
        String blockReason = response.path("promptFeedback").path("blockReason").asText("");
        if (!blockReason.isBlank() && !"BLOCK_REASON_UNSPECIFIED".equals(blockReason)) {
            throw new BusinessException(ErrorCode.AI_CONTENT_REJECTED);
        }
        JsonNode candidates = response.path("candidates");
        if (!candidates.isArray() || candidates.isEmpty()) throw invalidResponse("missing_candidates");
        JsonNode candidate = candidates.path(0);
        String finishReason = candidate.path("finishReason").asText("");
        switch (finishReason) {
            case "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY",
                    "IMAGE_PROHIBITED_CONTENT", "IMAGE_RECITATION", "ESCALATION", "PUP_LIMITED_DISABLED" ->
                    throw new BusinessException(ErrorCode.AI_CONTENT_REJECTED);
            case "STOP" -> { }
            case "MAX_TOKENS", "CONTINUATION" -> {
                log.warn("Photo draft response rejected (output_token_limit)");
                throw new BusinessException(ErrorCode.AI_RESPONSE_INCOMPLETE);
            }
            default -> throw invalidResponse("unexpected_finish_reason");
        }
        JsonNode parts = candidate.path("content").path("parts");
        if (!parts.isArray()) throw invalidResponse("missing_text_parts");
        StringBuilder result = new StringBuilder();
        for (JsonNode part : parts) {
            if (part.path("thought").asBoolean(false)) continue;
            if (!part.path("text").isString()) throw invalidResponse("non_text_part");
            result.append(part.path("text").asText());
            if (result.length() > 12000) throw invalidResponse("response_too_long");
        }
        return PhotoDraftContent.parse(mapper, result.toString());
    }

    private BusinessException invalidResponse(String reason) {
        log.warn("Photo draft response rejected ({})", reason);
        return new BusinessException(ErrorCode.AI_INVALID_RESPONSE);
    }

    private boolean hasTimeoutCause(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) return true;
        }
        return false;
    }
}
