package com.haazy.org.backend.errand.dto;

import com.haazy.org.backend.errand.entity.ErrandPhoto;
import com.haazy.org.backend.errand.repository.ErrandPhotoRepository.Metadata;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.UUID;

public final class ErrandPhotoDto {
    private ErrandPhotoDto() {}

    @Schema(name = "ErrandPhotoUploadRequest", requiredProperties = {"requestId", "image"})
    public record UploadRequest(
            @Schema(description = "새 사진마다 발급하는 UUID. 재시도에는 기존 값 사용", format = "uuid") UUID requestId,
            @Schema(description = "JPEG 또는 PNG 한 장", type = "string", format = "binary") String image) {}

    @Schema(name = "ErrandPhotoResponse")
    public record Response(
            Long id,
            @Schema(description = "사진 업로드 시 보낸 UUID", format = "uuid") String requestId,
            @Schema(description = "Bearer 인증 후 GET으로 사진을 받는 상대 경로") String url,
            String contentType,
            @Schema(description = "저장된 JPEG의 바이트 크기") long byteSize,
            int width,
            int height,
            LocalDateTime createdAt) {
        public static Response from(ErrandPhoto photo) {
            return new Response(photo.getId(), photo.getRequestId(), url(photo.getErrand().getId(), photo.getId()),
                    "image/jpeg", photo.getByteSize(), photo.getWidth(), photo.getHeight(), photo.getCreatedAt());
        }

        public static Response from(Metadata photo) {
            return new Response(photo.getId(), photo.getRequestId(), url(photo.getErrandId(), photo.getId()),
                    "image/jpeg", photo.getByteSize(), photo.getWidth(), photo.getHeight(), photo.getCreatedAt());
        }

        private static String url(Long errandId, Long photoId) {
            return "/api/errands/" + errandId + "/photos/" + photoId;
        }
    }
}
