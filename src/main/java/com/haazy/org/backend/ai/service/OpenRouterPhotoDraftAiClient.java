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
public class OpenRouterPhotoDraftAiClient implements PhotoDraftClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;

    public OpenRouterPhotoDraftAiClient(@Qualifier("openRouterPhotoDraftRestClient") RestClient client,
            ObjectMapper mapper, @Value("${app.ai.openrouter.api-key:}") String apiKey,
            @Value("${app.ai.openrouter.model:google/gemini-3.5-flash-lite}") String model) {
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
                "model", model,
                "max_tokens", 4096,
                "reasoning", Map.of("effort", "minimal", "exclude", true),
                "messages", List.of(
                        Map.of("role", "system", "content", PhotoDraftContent.instructions(postType, context)),
                        Map.of("role", "user", "content", List.of(
                                Map.of("type", "text", "text", PhotoDraftContent.userMessage(postType, context)),
                                Map.of("type", "image_url", "image_url", Map.of("url",
                                        "data:" + image.mimeType() + ";base64," + image.base64()))))));
        try {
            JsonNode response = client.post().uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(JsonNode.class);
            return parse(response);
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            log.warn("Photo draft OpenRouter provider returned HTTP {}", status);
            if (status == 429) throw new BusinessException(ErrorCode.AI_PROVIDER_RATE_LIMITED);
            if (status == 408 || status == 504) throw new BusinessException(ErrorCode.AI_TIMEOUT);
            if (status == 400 || status == 401 || status == 402 || status == 403 || status == 404) {
                throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
            }
            throw new BusinessException(ErrorCode.AI_PROVIDER_ERROR);
        } catch (ResourceAccessException exception) {
            log.warn("Photo draft OpenRouter connection failed ({})",
                    exception.getMostSpecificCause().getClass().getSimpleName());
            if (hasTimeoutCause(exception)) throw new BusinessException(ErrorCode.AI_TIMEOUT);
            throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        } catch (RestClientException | JacksonException exception) {
            if (hasTimeoutCause(exception)) {
                log.warn("Photo draft OpenRouter timed out while reading response");
                throw new BusinessException(ErrorCode.AI_TIMEOUT);
            }
            Throwable cause = exception;
            while (cause.getCause() != null) cause = cause.getCause();
            log.warn("Photo draft OpenRouter response could not be read ({})", cause.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.AI_INVALID_RESPONSE);
        }
    }

    private DraftResponse parse(JsonNode response) {
        if (response == null) throw invalidResponse("empty_response");
        if (response.hasNonNull("error")) throw new BusinessException(ErrorCode.AI_PROVIDER_ERROR);
        JsonNode choice = response.path("choices").path(0);
        switch (choice.path("finish_reason").asText("")) {
            case "content_filter" -> throw new BusinessException(ErrorCode.AI_CONTENT_REJECTED);
            case "length" -> {
                log.warn("Photo draft OpenRouter response rejected (output_token_limit)");
                throw new BusinessException(ErrorCode.AI_RESPONSE_INCOMPLETE);
            }
            case "error" -> throw new BusinessException(ErrorCode.AI_PROVIDER_ERROR);
            case "stop" -> { }
            default -> throw invalidResponse("unexpected_finish_reason");
        }
        JsonNode content = choice.path("message").path("content");
        if (!content.isString()) throw invalidResponse("missing_draft_text");
        return PhotoDraftContent.parse(mapper, content.asText());
    }

    private BusinessException invalidResponse(String reason) {
        log.warn("Photo draft OpenRouter response rejected ({})", reason);
        return new BusinessException(ErrorCode.AI_INVALID_RESPONSE);
    }

    private boolean hasTimeoutCause(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) return true;
        }
        return false;
    }
}
