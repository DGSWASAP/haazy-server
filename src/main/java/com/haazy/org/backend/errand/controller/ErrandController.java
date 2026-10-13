package com.haazy.org.backend.errand.controller;

import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandListResponseDto;
import com.haazy.org.backend.errand.service.ErrandService;
import com.haazy.org.backend.security.JwtPrincipal;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import com.haazy.org.backend.exception.ErrorResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "대신해드림", description = "대신해요 일 등록·목록·검색·카테고리 필터·내 글·상세·수정·삭제 API. 모든 요청에 Bearer JWT가 필요합니다. 로그인 후 Authorize에 accessToken을 입력하세요.")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/errands")
@RequiredArgsConstructor
public class ErrandController {

    private final ErrandService errandService;

    @Operation(summary = "일 등록", description = "실제로 존재하는 categoryId를 입력하세요. 요청자 ID는 JWT에서 결정됩니다. 성공하면 201과 생성된 글 ID를 반환합니다.")
    @ApiResponse(responseCode = "201", description = "성공: 일 등록", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "예시", value = "1")))
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands\"}")))
    @ApiResponse(responseCode = "400", description = "categoryId는 양수, title은 필수이며 최대 100자, price는 0 이상이어야 합니다. 잘못된 JSON·타입도 400입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "VALIDATION_FAILED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"VALIDATION_FAILED\",\"message\":\"요청 값이 올바르지 않습니다.\",\"path\":\"/api/errands\"}")))
    @ApiResponse(responseCode = "404", description = "카테고리를 찾을 수 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "CATEGORY_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"CATEGORY_NOT_FOUND\",\"message\":\"카테고리를 찾을 수 없습니다.\",\"path\":\"/api/errands\"}")))
    @PostMapping
    public ResponseEntity<Long> createErrand(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ErrandDto dto
    ) {
        Long errandId = errandService.createErrand(principal.id(), dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(errandId);
    }

    @Operation(summary = "일 목록 조회·검색·카테고리 필터", description = "예: /api/errands?keyword=편의점&categoryId=1&page=0&size=20. 제목·내용을 검색하며 최신순으로 조회합니다. 검색 결과가 없으면 200과 빈 content를 반환합니다.")
    @ApiResponse(responseCode = "200", description = "성공: 일 목록 조회·검색·카테고리 필터", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "예시", value = "{\"content\":[{\"id\":1,\"requesterId\":10,\"performerId\":null,\"categoryId\":1,\"title\":\"편의점에서 물 사다 주세요\",\"content\":\"기숙사 입구에서 받을게요.\",\"price\":2000,\"status\":\"MATCHING\",\"createdAt\":\"2026-10-13T17:30:00\"}],\"number\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1,\"first\":true,\"last\":true,\"numberOfElements\":1,\"empty\":false}")))
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands\"}")))
    @ApiResponse(responseCode = "400", description = "page는 0 이상, size는 1~100이어야 합니다. page=abc 같은 타입 오류도 400입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "VALIDATION_FAILED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"VALIDATION_FAILED\",\"message\":\"요청 값이 올바르지 않습니다.\",\"path\":\"/api/errands\"}")))
    @GetMapping
    public ResponseEntity<Page<ErrandListResponseDto>> getErrands(
            @Parameter(description = "제목·내용 검색어. 공백만 입력하면 전체 조회", example = "편의점") @RequestParam(required = false) String keyword,
            @Parameter(description = "카테고리 ID 필터. 생략하면 전체 카테고리", example = "1") @RequestParam(required = false) Long categoryId,
            @Parameter(description = "페이지 번호(0 이상)", example = "0", schema = @Schema(minimum = "0")) @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "한 페이지 크기(1~100)", example = "20", schema = @Schema(minimum = "1", maximum = "100")) @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(errandService.getErrands(keyword, categoryId, page, size));
    }

    @Operation(summary = "내가 등록한 일 조회", description = "JWT 사용자가 작성한 글을 최신순으로 조회합니다. page는 0부터 시작합니다.")
    @ApiResponse(responseCode = "200", description = "성공: 내가 등록한 일 조회", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "예시", value = "{\"content\":[{\"id\":1,\"requesterId\":10,\"performerId\":null,\"categoryId\":1,\"title\":\"편의점에서 물 사다 주세요\",\"content\":\"기숙사 입구에서 받을게요.\",\"price\":2000,\"status\":\"MATCHING\",\"createdAt\":\"2026-10-13T17:30:00\"}],\"number\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1,\"first\":true,\"last\":true,\"numberOfElements\":1,\"empty\":false}")))
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands/me\"}")))
    @ApiResponse(responseCode = "400", description = "page는 0 이상, size는 1~100이어야 합니다. page=abc 같은 타입 오류도 400입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "VALIDATION_FAILED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"VALIDATION_FAILED\",\"message\":\"요청 값이 올바르지 않습니다.\",\"path\":\"/api/errands/me\"}")))
    @GetMapping("/me")
    public ResponseEntity<Page<ErrandListResponseDto>> getMyErrands(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Parameter(description = "페이지 번호(0 이상)", example = "0", schema = @Schema(minimum = "0")) @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "한 페이지 크기(1~100)", example = "20", schema = @Schema(minimum = "1", maximum = "100")) @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(errandService.getMyErrands(principal.id(), page, size));
    }

    @Operation(summary = "일 상세 조회", description = "등록 응답으로 받은 errandId를 입력하세요. 존재하지 않는 글은 404입니다.")
    @ApiResponse(responseCode = "200", description = "성공: 일 상세 조회", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "예시", value = "{\"id\":1,\"requesterId\":10,\"performerId\":null,\"categoryId\":1,\"title\":\"편의점에서 물 사다 주세요\",\"content\":\"기숙사 입구에서 받을게요.\",\"price\":2000,\"status\":\"MATCHING\",\"createdAt\":\"2026-10-13T17:30:00\"}")))
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "400", description = "errandId가 숫자가 아닌 경우 400입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "VALIDATION_FAILED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"VALIDATION_FAILED\",\"message\":\"요청 값이 올바르지 않습니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "404", description = "심부름을 찾을 수 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"ERRAND_NOT_FOUND\",\"message\":\"심부름을 찾을 수 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @GetMapping("/{errandId}")
    public ResponseEntity<ErrandListResponseDto> getErrand(@Parameter(description = "등록된 글 ID", example = "1") @PathVariable Long errandId) {
        return ResponseEntity.ok(errandService.getErrand(errandId));
    }

    @Operation(summary = "일 수정", description = "본인이 작성한 MATCHING 상태의 글만 수정할 수 있습니다. PATCH이지만 categoryId·title·price는 모두 필수이며 content 생략 시 null로 변경됩니다. 성공하면 204이고 응답 본문은 없습니다.")
    @ApiResponse(responseCode = "204", description = "성공: 일 수정", content = @Content)
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "400", description = "입력 검증 실패(VALIDATION_FAILED) 또는 MATCHING이 아닌 글(ERRAND_NOT_EDITABLE)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {@ExampleObject(name = "VALIDATION_FAILED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"VALIDATION_FAILED\",\"message\":\"요청 값이 올바르지 않습니다.\",\"path\":\"/api/errands/1\"}"), @ExampleObject(name = "ERRAND_NOT_EDITABLE", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"ERRAND_NOT_EDITABLE\",\"message\":\"현재 상태에서는 심부름을 수정하거나 삭제할 수 없습니다.\",\"path\":\"/api/errands/1\"}")}))
    @ApiResponse(responseCode = "404", description = "글(ERRAND_NOT_FOUND) 또는 카테고리(CATEGORY_NOT_FOUND)가 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {@ExampleObject(name = "ERRAND_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"ERRAND_NOT_FOUND\",\"message\":\"심부름을 찾을 수 없습니다.\",\"path\":\"/api/errands/1\"}"), @ExampleObject(name = "CATEGORY_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"CATEGORY_NOT_FOUND\",\"message\":\"카테고리를 찾을 수 없습니다.\",\"path\":\"/api/errands/1\"}")}))
    @ApiResponse(responseCode = "403", description = "해당 심부름에 접근할 권한이 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_ACCESS_DENIED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":403,\"code\":\"ERRAND_ACCESS_DENIED\",\"message\":\"해당 심부름에 접근할 권한이 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @PatchMapping("/{errandId}")
    public ResponseEntity<Void> updateErrand(
            @Parameter(description = "등록된 글 ID", example = "1") @PathVariable Long errandId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ErrandDto dto
    ) {
        errandService.updateErrand(errandId, principal.id(), dto);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "일 삭제", description = "본인이 작성한 MATCHING 상태의 글만 삭제할 수 있습니다. 성공하면 204이고 응답 본문은 없습니다.")
    @ApiResponse(responseCode = "204", description = "성공: 일 삭제", content = @Content)
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "404", description = "심부름을 찾을 수 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"ERRAND_NOT_FOUND\",\"message\":\"심부름을 찾을 수 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "403", description = "해당 심부름에 접근할 권한이 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_ACCESS_DENIED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":403,\"code\":\"ERRAND_ACCESS_DENIED\",\"message\":\"해당 심부름에 접근할 권한이 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "400", description = "현재 상태에서는 심부름을 수정하거나 삭제할 수 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_NOT_EDITABLE", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"ERRAND_NOT_EDITABLE\",\"message\":\"현재 상태에서는 심부름을 수정하거나 삭제할 수 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @DeleteMapping("/{errandId}")
    public ResponseEntity<Void> deleteErrand(
            @Parameter(description = "등록된 글 ID", example = "1") @PathVariable Long errandId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        errandService.deleteErrand(errandId, principal.id());
        return ResponseEntity.noContent().build();
    }
}
