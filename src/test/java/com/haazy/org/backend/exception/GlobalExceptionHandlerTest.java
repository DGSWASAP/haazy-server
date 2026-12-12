package com.haazy.org.backend.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerMapping;

class GlobalExceptionHandlerTest {

    @ParameterizedTest
    @ValueSource(strings = "/auth/admin/users/{email}")
    @NullSource
    @ExtendWith(OutputCaptureExtension.class)
    void unexpectedFailureLogsRouteAndFramesWithoutRequestValues(String pattern, CapturedOutput output) {
        String path = "/auth/admin/users/synthetic@example.invalid";
        HttpServletRequest request = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(path);
        when(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)).thenReturn(pattern);
        var failure = new IllegalStateException("synthetic outer detail",
                new IllegalArgumentException("synthetic inner detail"));

        var response = new GlobalExceptionHandler().handleException(failure, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().code()).isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR.getCode());
        assertThat(response.getBody().path()).isEqualTo(path);
        assertThat(output.getAll()).contains(pattern == null ? "(unmapped)" : pattern,
                        "IllegalStateException", "IllegalArgumentException", getClass().getName())
                .doesNotContain("synthetic@example.invalid", "synthetic outer detail", "synthetic inner detail");
    }

    @ParameterizedTest
    @CsvSource({"/api/ai/post-drafts, AI_IMAGE_TOO_LARGE", "/lost/items/1/photos, IMAGE_TOO_LARGE"})
    void uploadLimitsKeepExistingAiErrorCodeAndUsePhotoCodeForLostItems(String path, String code) {
        HttpServletRequest request = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(path);

        var response = new GlobalExceptionHandler().handleOversizedUpload(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(code);
        assertThat(response.getBody().path()).isEqualTo(path);
    }

    @Test
    void preservesResponseStatusExceptionDetails() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        HttpServletRequest request = org.mockito.Mockito.mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/community/posts/1/comments/2");

        ResponseEntity<ErrorResponse> response = handler.handleResponseStatusException(
                new ResponseStatusException(HttpStatus.FORBIDDEN, "댓글 작성자만 수정할 수 있습니다."),
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("FORBIDDEN");
        assertThat(response.getBody().message()).isEqualTo("댓글 작성자만 수정할 수 있습니다.");
        assertThat(response.getBody().path()).isEqualTo("/community/posts/1/comments/2");
    }
}
