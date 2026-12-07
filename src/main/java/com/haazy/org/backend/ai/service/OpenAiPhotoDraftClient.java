package com.haazy.org.backend.ai.service;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.ImagePreprocessor.PreparedImage;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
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
public class OpenAiPhotoDraftClient implements PhotoDraftClient {
    private static final URI ENDPOINT = URI.create("https://api.openai.com/v1/responses");
    private static final Map<String, Object> DRAFT_SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of("title", Map.of("type", "string"), "content", Map.of("type", "string")),
            "required", List.of("title", "content"),
            "additionalProperties", false);

    private final RestClient client;
    private final ObjectMapper mapper;
    private final String apiKey;

    public OpenAiPhotoDraftClient(@Qualifier("openAiPhotoDraftRestClient") RestClient client,
            ObjectMapper mapper, @Value("${app.ai.openai.api-key:}") String apiKey) {
        this.client = client;
        this.mapper = mapper;
        this.apiKey = apiKey.strip();
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    @Override
    public DraftResponse generate(PreparedImage image, PostType postType, String context) {
        if (!isConfigured()) throw new BusinessException(ErrorCode.AI_UNAVAILABLE);
        var payload = Map.of(
                "model", "gpt-6-luna",
                "store", false,
                "max_output_tokens", 1200,
                "reasoning", Map.of("effort", "none"),
                "instructions", PhotoDraftContent.instructions(postType, context),
                "input", List.of(Map.of("role", "user", "content", List.of(
                        Map.of("type", "input_text", "text", PhotoDraftContent.userMessage(postType, context)),
                        Map.of("type", "input_image", "detail", "low", "image_url",
                                "data:" + image.mimeType() + ";base64," + image.base64())))),
                "text", Map.of("format", Map.of(
                        "type", "json_schema", "name", "haazy_photo_draft", "strict", true, "schema", DRAFT_SCHEMA)));
        try {
            var response = client.post().uri(ENDPOINT)
                    .headers(headers -> headers.setBearerAuth(apiKey))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .onStatus(status -> status.is3xxRedirection(), (request, redirect) -> {
                        throw new BusinessException(ErrorCode.AI_PROVIDER_ERROR);
                    })
                    .body(JsonNode.class);
            return parse(response);
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            log.warn("Photo draft OpenAI provider returned HTTP {}", status);
            throw new BusinessException(switch (status) {
                case 429 -> ErrorCode.AI_PROVIDER_RATE_LIMITED;
                case 408, 504 -> ErrorCode.AI_TIMEOUT;
                case 400, 401, 402, 403, 404 -> ErrorCode.AI_UNAVAILABLE;
                default -> ErrorCode.AI_PROVIDER_ERROR;
            });
        } catch (ResourceAccessException exception) {
            log.warn("Photo draft OpenAI connection failed");
            throw new BusinessException(isTimeout(exception) ? ErrorCode.AI_TIMEOUT : ErrorCode.AI_UNAVAILABLE);
        } catch (RestClientException | JacksonException exception) {
            log.warn("Photo draft OpenAI response could not be read");
            throw new BusinessException(isTimeout(exception) ? ErrorCode.AI_TIMEOUT : ErrorCode.AI_INVALID_RESPONSE);
        }
    }

    private DraftResponse parse(JsonNode response) {
        if (response == null) throw new BusinessException(ErrorCode.AI_INVALID_RESPONSE);
        if (response.hasNonNull("error")) throw new BusinessException(ErrorCode.AI_PROVIDER_ERROR);
        switch (response.path("status").asText("")) {
            case "incomplete" -> {
                throw new BusinessException(switch (response.path("incomplete_details").path("reason").asText("")) {
                    case "content_filter" -> ErrorCode.AI_CONTENT_REJECTED;
                    case "max_output_tokens" -> ErrorCode.AI_RESPONSE_INCOMPLETE;
                    default -> ErrorCode.AI_INVALID_RESPONSE;
                });
            }
            case "failed" -> throw new BusinessException(ErrorCode.AI_PROVIDER_ERROR);
            case "completed" -> { }
            default -> throw new BusinessException(ErrorCode.AI_INVALID_RESPONSE);
        }
        var draft = new StringBuilder();
        for (var output : response.path("output")) {
            if (!"message".equals(output.path("type").asText(""))) continue;
            for (var content : output.path("content")) {
                switch (content.path("type").asText("")) {
                    case "refusal" -> throw new BusinessException(ErrorCode.AI_CONTENT_REJECTED);
                    case "output_text" -> {
                        if (content.path("text").isString()) draft.append(content.path("text").asText());
                    }
                    default -> { }
                }
            }
        }
        return PhotoDraftContent.parse(mapper, draft.toString());
    }

    private boolean isTimeout(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException) return true;
        }
        return false;
    }
}
