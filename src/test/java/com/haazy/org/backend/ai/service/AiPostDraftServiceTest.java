package com.haazy.org.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.ai.dto.AiPostDto.DraftResponse;
import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.ImagePreprocessor.PreparedImage;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class AiPostDraftServiceTest {
    private final ImagePreprocessor images = mock(ImagePreprocessor.class);
    private final PhotoDraftClient client = mock(PhotoDraftClient.class);
    private final AiRequestLimiter limiter = new AiRequestLimiter(Duration.ZERO, 1);
    private final AiPostDraftService service = new AiPostDraftService(images, client, limiter);
    private final MockMultipartFile image = new MockMultipartFile("image", new byte[] {1});

    @Test
    void checksConfigurationBeforeImageProcessingOrProviderRequest() {
        when(client.isConfigured()).thenReturn(false);
        assertError(() -> service.generate(1L, image, PostType.COMMUNITY, ""), ErrorCode.AI_UNAVAILABLE);
        verifyNoInteractions(images);
        limiter.acquire(1L).close();
    }

    @Test
    void validatesRequestBeforeProcessingImage() {
        assertError(() -> service.generate(null, image, PostType.COMMUNITY, ""), ErrorCode.VALIDATION_FAILED);
        assertError(() -> service.generate(1L, image, null, ""), ErrorCode.VALIDATION_FAILED);
        assertError(() -> service.generate(1L, image, PostType.COMMUNITY, null), ErrorCode.VALIDATION_FAILED);
        assertError(() -> service.generate(1L, image, PostType.COMMUNITY, "가".repeat(1001)), ErrorCode.VALIDATION_FAILED);
        verifyNoInteractions(images, client);
    }

    @Test
    void forwardsOnlyPreparedImageAndTrimmedContext() {
        PreparedImage prepared = new PreparedImage("image/jpeg", "cHJlcGFyZWQ=");
        DraftResponse draft = new DraftResponse("제목", "본문");
        when(client.isConfigured()).thenReturn(true);
        when(images.prepare(image)).thenReturn(prepared);
        when(client.generate(prepared, PostType.ERRAND, "부탁해요")).thenReturn(draft);
        assertThat(service.generate(1L, image, PostType.ERRAND, "  부탁해요  ")).isEqualTo(draft);
        verify(client).generate(prepared, PostType.ERRAND, "부탁해요");
        limiter.acquire(2L).close();
    }

    @Test
    void retriesLanguageFailureOnceWithoutReprocessingTheImage() {
        PreparedImage prepared = new PreparedImage("image/jpeg", "cHJlcGFyZWQ=");
        DraftResponse draft = new DraftResponse("KitKat F1 포장지", "빨간 포장지에 자동차 모양이 보입니다.");
        when(client.isConfigured()).thenReturn(true);
        when(images.prepare(image)).thenReturn(prepared);
        when(client.generate(prepared, PostType.COMMUNITY, "간식"))
                .thenThrow(new PhotoDraftContent.NonKoreanDraftException()).thenReturn(draft);

        assertThat(service.generate(1L, image, PostType.COMMUNITY, "  간식  ")).isEqualTo(draft);
        verify(images).prepare(image);
        verify(client, times(2)).generate(prepared, PostType.COMMUNITY, "간식");
        limiter.acquire(2L).close();
    }

    @Test
    void stopsAfterSecondLanguageFailureAndReleasesConcurrency() {
        PreparedImage prepared = new PreparedImage("image/jpeg", "cHJlcGFyZWQ=");
        when(client.isConfigured()).thenReturn(true);
        when(images.prepare(image)).thenReturn(prepared);
        when(client.generate(prepared, PostType.COMMUNITY, ""))
                .thenThrow(new PhotoDraftContent.NonKoreanDraftException());

        assertError(() -> service.generate(1L, image, PostType.COMMUNITY, ""), ErrorCode.AI_INVALID_RESPONSE);
        verify(client, times(2)).generate(prepared, PostType.COMMUNITY, "");
        limiter.acquire(2L).close();
    }

    @Test
    void doesNotRetryOtherInvalidProviderResponses() {
        PreparedImage prepared = new PreparedImage("image/jpeg", "cHJlcGFyZWQ=");
        when(client.isConfigured()).thenReturn(true);
        when(images.prepare(image)).thenReturn(prepared);
        when(client.generate(prepared, PostType.COMMUNITY, ""))
                .thenThrow(new BusinessException(ErrorCode.AI_INVALID_RESPONSE));

        assertError(() -> service.generate(1L, image, PostType.COMMUNITY, ""), ErrorCode.AI_INVALID_RESPONSE);
        verify(client).generate(prepared, PostType.COMMUNITY, "");
        limiter.acquire(2L).close();
    }

    @Test
    void releasesConcurrencyWhenProviderFails() {
        when(client.isConfigured()).thenReturn(true);
        when(images.prepare(image)).thenReturn(new PreparedImage("image/jpeg", "cHJlcGFyZWQ="));
        when(client.generate(any(), eq(PostType.LOST), eq("")))
                .thenThrow(new BusinessException(ErrorCode.AI_TIMEOUT));
        assertError(() -> service.generate(1L, image, PostType.LOST, ""), ErrorCode.AI_TIMEOUT);
        limiter.acquire(2L).close();
    }

    private void assertError(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }
}
