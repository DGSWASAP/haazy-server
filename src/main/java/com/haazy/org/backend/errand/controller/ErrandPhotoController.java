package com.haazy.org.backend.errand.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.errand.dto.ErrandPhotoDto.Response;
import com.haazy.org.backend.errand.dto.ErrandPhotoDto.UploadRequest;
import com.haazy.org.backend.errand.service.ErrandPhotoService;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/errands/{errandId}/photos")
@RequiredArgsConstructor
@Tag(name = "대신해드림")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(responseCode = "401", description = "유효한 Bearer JWT 필요",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
@ApiResponse(responseCode = "404", description = "게시글 또는 해당 게시글의 사진 없음",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
public class ErrandPhotoController {
    private final ErrandPhotoService photos;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequestBody(required = true, content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
            schema = @Schema(implementation = UploadRequest.class)))
    @Operation(summary = "심부름 사진 첨부", description = "모집 중(MATCHING)인 심부름의 작성자만 첨부할 수 있습니다. 선정 이후 사진은 읽기 전용입니다. multipart의 image와 requestId(UUID)가 필수입니다. JPEG/PNG 원본 5MiB·2000만 화소 이하, 게시글당 최대 5장입니다. 사진은 최대 변 2048px JPEG로 변환하고 EXIF/GPS를 제거해 DB에 저장합니다. 같은 사진의 재시도에는 같은 requestId를 사용하며 새 사진을 중복 생성하지 않습니다. 목록·상세 응답의 photos에서 첨부 결과를 확인합니다.")
    @ApiResponse(responseCode = "201", description = "첨부 완료 또는 같은 업로드 재시도 결과",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class)))
    @ApiResponse(responseCode = "400", description = "필수값·UUID·사진 형식 오류 또는 모집 중이 아님(VALIDATION_FAILED/INVALID_IMAGE/ERRAND_NOT_EDITABLE)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "게시글 작성자가 아님(ERRAND_ACCESS_DENIED)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "5장 제한 또는 같은 requestId에 다른 사진·이미 삭제된 사진(ERRAND_PHOTO_LIMIT_EXCEEDED/ERRAND_PHOTO_REQUEST_CONFLICT)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "413", description = "사진 또는 요청 용량 초과(IMAGE_TOO_LARGE)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "415", description = "multipart/form-data가 아님(UNSUPPORTED_MEDIA_TYPE)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Response> upload(
            @PathVariable Long errandId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Parameter(hidden = true) @RequestParam UUID requestId,
            @Parameter(hidden = true) @RequestParam("image") MultipartFile image) {
        Response response = photos.upload(errandId, principal.id(), requestId, image);
        return ResponseEntity.created(URI.create(response.url())).cacheControl(CacheControl.noStore()).body(response);
    }

    @GetMapping("/{photoId}")
    @Operation(summary = "심부름 사진 조회", description = "게시글과 동일하게 로그인한 사용자가 조회할 수 있습니다. 상대 경로 url에 Bearer 헤더를 붙여 GET합니다. JPEG 바이트를 반환하며 사진 메타데이터는 게시글 목록·상세의 photos에 포함됩니다.")
    @ApiResponse(responseCode = "200", description = "정제된 JPEG 이미지",
            content = @Content(mediaType = "image/jpeg", schema = @Schema(type = "string", format = "binary")))
    public ResponseEntity<byte[]> download(@PathVariable Long errandId, @PathVariable Long photoId) {
        byte[] bytes = photos.download(errandId, photoId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .contentLength(bytes.length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename("errand-" + errandId + "-" + photoId + ".jpg").build().toString())
                .body(bytes);
    }

    @DeleteMapping("/{photoId}")
    @Operation(summary = "심부름 사진 삭제", description = "모집 중(MATCHING)인 심부름의 작성자만 사진 데이터를 삭제할 수 있습니다. 이미 삭제한 사진의 재시도는 선정 이후에도 204입니다. 삭제한 사진은 조회·목록에서 제외되며 같은 업로드 requestId로 복원되지 않습니다. 중복 방지용 ID·해시·시각만 게시글이 존재하는 동안 보관합니다. 게시글을 삭제하면 이 기록도 함께 삭제됩니다.")
    @ApiResponse(responseCode = "204", description = "사진 삭제 완료", content = @Content)
    @ApiResponse(responseCode = "400", description = "모집 중이 아님(ERRAND_NOT_EDITABLE)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "게시글 작성자가 아님(ERRAND_ACCESS_DENIED)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Void> delete(@PathVariable Long errandId, @PathVariable Long photoId,
                                       @AuthenticationPrincipal JwtPrincipal principal) {
        photos.delete(errandId, photoId, principal.id());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
