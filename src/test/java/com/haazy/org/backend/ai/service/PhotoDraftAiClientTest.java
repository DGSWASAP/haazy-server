package com.haazy.org.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.ImagePreprocessor.PreparedImage;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;

class PhotoDraftAiClientTest {
    private static final String MODEL = "gemma-4-31b-it";
    private static final String GENERATE_URI = "https://generativelanguage.googleapis.com/v1beta/models/"
            + MODEL + ":generateContent";
    private static final String UPSTREAM_SECRET = "private-upstream-response-secret";
    private final ObjectMapper mapper = new ObjectMapper();
    private final PreparedImage image = new PreparedImage("image/jpeg", "dGVzdC1pbWFnZQ==");
    private MockRestServiceServer server;
    private PhotoDraftAiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PhotoDraftAiClient(builder.build(), mapper, "test-api-key", MODEL);
    }

    @AfterEach
    void verifyRequests() { server.verify(); }

    @Test
    void sendsImageAndContextAsJsonWithServerKeyAndSelectedModel() {
        server.expect(requestTo(GENERATE_URI))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "test-api-key"))
                .andExpect(header("Content-Type", "application/json"))
                .andExpect(request -> {
                    var body = mapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
                    assertThat(request.getHeaders().getFirst("Authorization")).isNull();
                    assertThat(body.path("generationConfig").path("maxOutputTokens").asInt()).isEqualTo(4096);
                    assertThat(body.path("generationConfig").path("thinkingConfig").path("thinkingLevel").asText())
                            .isEqualTo("minimal");
                    assertThat(body.path("systemInstruction").path("parts").path(0).path("text").asText())
                            .contains("Korean (ko-KR)", "중국어·일본어");
                    assertThat(body.path("contents").path(0).path("role").asText()).isEqualTo("user");
                    var parts = body.path("contents").path(0).path("parts");
                    assertThat(parts.path(0).path("text").asText())
                            .contains("분실한 물건", "도서관에서 잃어버렸어요");
                    assertThat(parts.path(1).path("inlineData").path("mimeType").asText()).isEqualTo("image/jpeg");
                    assertThat(parts.path(1).path("inlineData").path("data").asText()).isEqualTo("dGVzdC1pbWFnZQ==");
                    assertThat(body.toString()).doesNotContain("test-api-key");
                })
                .andRespond(withSuccess(completion("STOP", "{\"title\":\"검은 지갑\",\"content\":\"검은색 지갑을 찾습니다.\"}"),
                        MediaType.APPLICATION_JSON));

        assertThat(client.generate(image, PostType.LOST, "도서관에서 잃어버렸어요"))
                .isEqualTo(new DraftResponse("검은 지갑", "검은색 지갑을 찾습니다."));
    }

    @Test
    void rejectsChineseWordsMixedIntoKoreanDraft() {
        expectCompletion("STOP", "{\"title\":\"KitKat F1 포장지\",\"content\":\"빨간 포장에 大约의 제품이 보입니다.\"}");
        assertThatThrownBy(() -> client.generate(image, PostType.COMMUNITY, ""))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AI_INVALID_RESPONSE));
    }

    @Test
    void acceptsFencedJsonAndTrimsDraftFields() {
        expectCompletion("STOP", "```json\n{\"title\":\"  지갑  \",\"content\":\"  주인을 찾습니다.  \"}\n```");
        assertThat(client.generate(image, PostType.FOUND, ""))
                .isEqualTo(new DraftResponse("지갑", "주인을 찾습니다."));
    }

    @Test
    void acceptsExactlyMaximumDraftLengths() {
        expectCompletion("STOP", mapper.writeValueAsString(Map.of("title", "가".repeat(100),
                "content", "나".repeat(2000))));
        var result = client.generate(image, PostType.COMMUNITY, "");
        assertThat(result.title()).hasSize(100);
        assertThat(result.content()).hasSize(2000);
    }

    @Test
    void rejectsMalformedOrIncompleteDrafts() {
        List<String> invalid = List.of("not json", "null", "[]", "{}",
                "{\"title\":\"제목\"}", "{\"title\":123,\"content\":\"본문\"}",
                "{\"title\":\" \",\"content\":\"본문\"}",
                "{\"title\":\"제목\",\"content\":\"  \"}",
                "{\"title\":\"줄\\n바꿈\",\"content\":\"본문\"}",
                "{\"title\":\"줄\\r바꿈\",\"content\":\"본문\"}",
                "{\"title\":\"제목\",\"content\":\"본문\",\"extra\":\"값\"}",
                "{\"title\":\"제목\",\"content\":\"본문\"} {\"extra\":\"뒤따르는 객체\"}",
                mapper.writeValueAsString(Map.of("title", "가".repeat(101), "content", "본문")),
                mapper.writeValueAsString(Map.of("title", "제목", "content", "나".repeat(2001))),
                "```json\n{\"title\":\"제목\",\"content\":\"본문\"}");
        for (String text : invalid) {
            server.reset();
            expectCompletion("STOP", text);
            expectError(ErrorCode.AI_INVALID_RESPONSE);
            server.verify();
        }
    }

    @Test
    void rejectsMissingCandidatesAndInvalidContent() {
        for (String body : List.of("{}", "{\"candidates\":[]}",
                "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":null}]}",
                "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[]}}]}",
                "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":123}]}}]}",
                completion("OTHER", "{\"title\":\"제목\",\"content\":\"본문\"}"))) {
            server.reset();
            server.expect(requestTo(GENERATE_URI))
                    .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            expectError(ErrorCode.AI_INVALID_RESPONSE);
            server.verify();
        }
    }

    @Test
    void mapsIncompleteGenerationsToSpecificErrorEvenWhenTextLooksComplete() {
        for (String reason : List.of("MAX_TOKENS", "CONTINUATION")) {
            server.reset();
            expectCompletion(reason, "{\"title\":\"제목\",\"content\":\"본문\"}");
            expectError(ErrorCode.AI_RESPONSE_INCOMPLETE);
            server.verify();
        }
    }

    @Test
    void mapsBlockedCandidateFinishReasonsWithoutReturningAnyDraft() {
        for (String reason : List.of("SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII",
                "IMAGE_SAFETY", "IMAGE_PROHIBITED_CONTENT")) {
            server.reset();
            expectCompletion(reason, "{\"title\":\"제목\",\"content\":\"본문\"}");
            expectError(ErrorCode.AI_CONTENT_REJECTED);
            server.verify();
        }
    }

    @Test
    void mapsPromptFeedbackBlockBeforeAccessingCandidates() {
        server.expect(requestTo(GENERATE_URI))
                .andRespond(withSuccess("{\"promptFeedback\":{\"blockReason\":\"SAFETY\",\"blockReasonMessage\":\""
                        + UPSTREAM_SECRET + "\"}}", MediaType.APPLICATION_JSON));
        expectError(ErrorCode.AI_CONTENT_REJECTED);
    }

    @Test
    void concatenatesTextPartsAndIgnoresPrivateThinkingParts() {
        String response = mapper.writeValueAsString(Map.of("candidates", List.of(Map.of(
                "finishReason", "STOP", "content", Map.of("parts", List.of(
                        Map.of("thought", true, "text", UPSTREAM_SECRET),
                        Map.of("text", "{\"title\":\"지갑\","),
                        Map.of("thought", true, "text", "never include this reasoning in output"),
                        Map.of("text", "\"content\":\"주인을 찾습니다.\"}")))))));
        server.expect(requestTo(GENERATE_URI)).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertThat(client.generate(image, PostType.FOUND, ""))
                .isEqualTo(new DraftResponse("지갑", "주인을 찾습니다."));
    }

    @Test
    void rejectsResponsesThatOnlyContainThinkingEvenWhenItLooksLikeDraftJson() {
        String response = mapper.writeValueAsString(Map.of("candidates", List.of(Map.of(
                "finishReason", "STOP", "content", Map.of("parts", List.of(
                        Map.of("thought", true, "text", "{\"title\":\"제목\",\"content\":\"본문\"}")))))));
        server.expect(requestTo(GENERATE_URI)).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        expectError(ErrorCode.AI_INVALID_RESPONSE);
    }

    @Test
    void mapsUpstreamErrorsWithoutExposingProviderBody() {
        Map<HttpStatus, ErrorCode> errors = Map.of(
                HttpStatus.TOO_MANY_REQUESTS, ErrorCode.AI_PROVIDER_RATE_LIMITED,
                HttpStatus.BAD_REQUEST, ErrorCode.AI_UNAVAILABLE,
                HttpStatus.UNAUTHORIZED, ErrorCode.AI_UNAVAILABLE,
                HttpStatus.FORBIDDEN, ErrorCode.AI_UNAVAILABLE,
                HttpStatus.NOT_FOUND, ErrorCode.AI_UNAVAILABLE,
                HttpStatus.PAYMENT_REQUIRED, ErrorCode.AI_PROVIDER_ERROR,
                HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.AI_PROVIDER_ERROR,
                HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.AI_PROVIDER_ERROR);
        errors.forEach((status, code) -> {
            server.reset();
            server.expect(requestTo(GENERATE_URI))
                    .andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":\"" + UPSTREAM_SECRET + "\"}"));
            expectError(code);
            server.verify();
        });
    }

    @Test
    void mapsReadTimeoutWithoutExposingDetails() {
        server.expect(requestTo(GENERATE_URI))
                .andRespond(request -> { throw new SocketTimeoutException(UPSTREAM_SECRET); });
        expectError(ErrorCode.AI_TIMEOUT);
    }

    @Test
    void mapsBodyReadTimeoutWrappedByRestClientWithoutExposingDetails() {
        server.expect(requestTo(GENERATE_URI))
                .andRespond(request -> {
                    throw new RestClientException(UPSTREAM_SECRET,
                            new SocketTimeoutException(UPSTREAM_SECRET));
                });
        expectError(ErrorCode.AI_TIMEOUT);
    }

    @Test
    void mapsConnectionFailureWithoutExposingDetails() {
        server.expect(requestTo(GENERATE_URI))
                .andRespond(request -> { throw new IOException(UPSTREAM_SECRET); });
        expectError(ErrorCode.AI_UNAVAILABLE);
    }

    @Test
    void rejectsMissingConfigurationBeforeAnyRequest() {
        PhotoDraftAiClient unconfigured = new PhotoDraftAiClient(RestClient.create(), mapper, " ", MODEL);
        assertThat(unconfigured.isConfigured()).isFalse();
        assertThatThrownBy(() -> unconfigured.generate(image, PostType.COMMUNITY, ""))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE));
    }

    private void expectCompletion(String finishReason, String text) {
        server.expect(requestTo(GENERATE_URI))
                .andRespond(withSuccess(completion(finishReason, text), MediaType.APPLICATION_JSON));
    }

    private String completion(String finishReason, String text) {
        return mapper.writeValueAsString(Map.of("candidates", List.of(Map.of(
                "finishReason", finishReason, "content", Map.of("parts", List.of(Map.of("text", text)))))));
    }

    private void expectError(ErrorCode code) {
        assertThatThrownBy(() -> client.generate(image, PostType.COMMUNITY, ""))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(code);
                    assertThat(error.getMessage()).doesNotContain(UPSTREAM_SECRET);
                    assertThat(error.getCause()).isNull();
                });
    }
}
