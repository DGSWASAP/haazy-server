package com.haazy.org.backend.errand.controller;

import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandListResponseDto;
import com.haazy.org.backend.errand.service.ErrandService;
import com.haazy.org.backend.security.JwtPrincipal;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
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
import org.springframework.http.MediaType;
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

@Tag(name = "대신해드림", description = "대신해요 일 등록·목록·검색·카테고리 필터·상세·수정·삭제 API. 모든 요청에 Bearer JWT가 필요합니다. 로그인 후 Authorize에 accessToken을 입력하세요.")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping(value = "/api/errands", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class ErrandController {

    private final ErrandService errandService;

    @Operation(summary = "일 등록", description = """
            ### 사용 방법
            로그인 후 Authorize에 accessToken을 입력하고 Try it out으로 요청합니다.
            categoryId는 실제 DB에 존재하는 카테고리 ID로 바꾸세요. 작성자는 JWT에서 자동으로 결정됩니다.

            ### 요청 예시
            ```json
            {"categoryId":1,"title":"편의점에서 물 사다 주세요","content":"기숙사 입구에서 받을게요.","price":2000}
            ```

            ### 입력 조건
            - categoryId: 필수, 1 이상, 존재하는 카테고리
            - title: 필수, 공백만 입력 불가, 최대 100자
            - content: 선택, 최대 10,000자
            - price: 필수, 정수, 0 이상

            ### 성공
            201 Created와 생성된 글 ID를 반환합니다. 예: 1. 신규 상태는 MATCHING입니다. 생성된 글 ID로 POST /api/errands/{errandId}/photos에 사진을 첨부합니다.
            보상 포인트 전액을 보관합니다. 잔액이 부족하면 글과 보관 기록을 함께 되돌립니다.

            ### 오류
            - 400 VALIDATION_FAILED: 필수값 누락, 제목 101자 이상, 음수 보상금, JSON·타입 오류
            - 401 UNAUTHORIZED: JWT 없음·만료·잘못된 토큰
            - 404 CATEGORY_NOT_FOUND: 존재하지 않는 카테고리
            """)
    @ApiResponse(responseCode = "201", description = "성공: 일 등록", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "예시", value = "1")))
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands\"}")))
    @ApiResponse(responseCode = "400", description = "categoryId는 양수, title은 필수이며 최대 100자, price는 0 이상이어야 합니다. 잘못된 JSON·타입도 400입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "VALIDATION_FAILED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"VALIDATION_FAILED\",\"message\":\"요청 값이 올바르지 않습니다.\",\"path\":\"/api/errands\"}")))
    @ApiResponse(responseCode = "404", description = "카테고리를 찾을 수 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "CATEGORY_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"CATEGORY_NOT_FOUND\",\"message\":\"카테고리를 찾을 수 없습니다.\",\"path\":\"/api/errands\"}")))
    @ApiResponse(responseCode = "409", description = "사용 가능 포인트 부족(INSUFFICIENT_POINTS). 글과 보관 기록 모두 저장되지 않음",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping
    public ResponseEntity<Long> createErrand(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Validated(ErrandDto.Create.class) @RequestBody ErrandDto dto
    ) {
        Long errandId = errandService.createErrand(principal.id(), dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(errandId);
    }

    @Operation(summary = "일 목록 조회·검색·카테고리 필터", description = """
            ### 사용 방법
            전체 목록, 제목·내용 검색, 카테고리 필터를 같은 API로 조회합니다.
            검색어와 카테고리를 함께 입력하면 두 조건에 모두 맞는 글을 조회합니다.
            최신 작성일 순으로 정렬하며, 작성일이 같으면 글 ID가 큰 순서입니다.

            ### 조회 예시
            - 전체 목록: /api/errands
            - 검색: /api/errands?keyword=편의점
            - 카테고리: /api/errands?categoryId=1
            - 함께 조회: /api/errands?keyword=편의점&categoryId=1&page=0&size=20

            ### 입력 조건
            - keyword: 선택, 앞뒤 공백 제거, 공백만 입력하면 전체 조회
            - categoryId: 선택, 양수
            - page: 기본 0, 0 이상
            - size: 기본 20, 1~100

            ### 성공
            200 OK와 페이지 정보를 반환합니다. content는 글 목록, totalElements는 전체 글 수입니다. 각 글의 photos는 활성 사진 메타데이터 배열이며 없으면 []입니다. 사진 URL 조회에도 Bearer 헤더가 필요합니다.
            검색 결과가 없거나 결과를 넘어선 페이지는 200과 빈 content를 반환합니다.
            없는 양수 카테고리 ID로 필터해도 빈 목록을 반환합니다.

            ### 오류
            - 400 VALIDATION_FAILED: page=-1, page=abc, size=0, size=101 등 범위·타입 오류
            - 401 UNAUTHORIZED: JWT 없음·만료·잘못된 토큰
            """)
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true, description = "성공: 일 목록 조회·검색·카테고리 필터", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "예시", value = "{\"content\":[{\"id\":1,\"requesterId\":10,\"performerId\":null,\"categoryId\":1,\"title\":\"편의점에서 물 사다 주세요\",\"content\":\"기숙사 입구에서 받을게요.\",\"price\":2000,\"status\":\"MATCHING\",\"createdAt\":\"2026-10-13T17:30:00\",\"photos\":[]}],\"number\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1,\"first\":true,\"last\":true,\"numberOfElements\":1,\"empty\":false}")))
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

    @Operation(summary = "내가 등록한 일 조회", description = """
            ### 사용 방법
            JWT 사용자가 작성한 글만 최신순으로 조회합니다. 사용자 ID를 따로 입력하지 않습니다.
            예: /api/errands/me?page=0&size=20

            ### 입력 조건
            - page: 기본 0, 0 이상
            - size: 기본 20, 1~100

            ### 성공
            200 OK와 페이지 정보를 반환합니다. 등록한 글이 없으면 content는 빈 배열입니다.

            ### 오류
            - 400 VALIDATION_FAILED: page=-1, page=abc, size=0 등 범위·타입 오류
            - 401 UNAUTHORIZED: JWT 없음·만료·잘못된 토큰
            """)
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true, description = "성공: 내가 등록한 일 조회", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "예시", value = "{\"content\":[{\"id\":1,\"requesterId\":10,\"performerId\":null,\"categoryId\":1,\"title\":\"편의점에서 물 사다 주세요\",\"content\":\"기숙사 입구에서 받을게요.\",\"price\":2000,\"status\":\"MATCHING\",\"createdAt\":\"2026-10-13T17:30:00\",\"photos\":[]}],\"number\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1,\"first\":true,\"last\":true,\"numberOfElements\":1,\"empty\":false}")))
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

    @GetMapping("/me/history")
    @Operation(summary = "내 심부름 내역", description = """
            ### 사용 방법
            로그인 후 **Authorize**에 `accessToken`을 입력하고 실행합니다. 사용자 ID는 토큰에서 확인합니다.

            ### 응답
            내가 요청했거나 수행자로 지정된 심부름을 등록 최신순으로 반환합니다.
            `requesterId`는 요청자, `performerId`는 수행자입니다. 수행자가 정해지기 전에는 `performerId`가 `null`입니다.
            `price`는 보상 포인트(P)이고 `createdAt`은 글 등록 시각입니다. 내역이 없으면 `content`는 빈 배열입니다.
            """)
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true, description = "내 심부름 내역과 페이지 정보 반환",
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(name = "심부름 내역", value = """
                            {
                              "content": [
                                {
                                  "id": 15,
                                  "requesterId": 10,
                                  "performerId": null,
                                  "categoryId": 1,
                                  "title": "편의점에서 물 사다 주세요",
                                  "content": "기숙사 입구에서 받을게요.",
                                  "price": 2000,
                                  "status": "MATCHING",
                                  "createdAt": "2026-11-03T17:00:00",
                                  "photos": []
                                }
                              ],
                              "number": 0,
                              "size": 20,
                              "totalElements": 1,
                              "totalPages": 1,
                              "first": true,
                              "last": true,
                              "numberOfElements": 1,
                              "empty": false
                            }
                            """)))
    @ApiResponse(responseCode = "400", description = "페이지 번호 또는 크기의 범위·형식 오류",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = "액세스 토큰이 없거나 만료되었거나 유효하지 않음",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<Page<ErrandListResponseDto>> getMyHistory(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Parameter(description = "페이지 번호. 첫 페이지는 0입니다.", example = "0",
                    schema = @Schema(minimum = "0"))
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "페이지당 항목 수. 1~100개까지 조회할 수 있습니다.", example = "20",
                    schema = @Schema(minimum = "1", maximum = "100"))
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(errandService.getMyHistory(principal.id(), page, size));
    }

    @Operation(summary = "일 상세 조회", description = """
            ### 사용 방법
            등록 응답으로 받은 글 ID를 errandId에 입력합니다. 예: /api/errands/1

            ### 성공
            200 OK와 글 정보를 반환합니다.
            requesterId는 작성자, performerId는 수행자, price는 보상 포인트(P), createdAt은 작성 일시입니다.
            신규 글의 performerId는 null이고 status는 MATCHING입니다.

            ### 오류
            - 400 VALIDATION_FAILED: errandId에 abc처럼 숫자가 아닌 값 입력
            - 401 UNAUTHORIZED: JWT 없음·만료·잘못된 토큰
            - 404 ERRAND_NOT_FOUND: 존재하지 않는 글
            """)
    @ApiResponse(responseCode = "200", useReturnTypeSchema = true, description = "성공: 일 상세 조회", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "예시", value = "{\"id\":1,\"requesterId\":10,\"performerId\":null,\"categoryId\":1,\"title\":\"편의점에서 물 사다 주세요\",\"content\":\"기숙사 입구에서 받을게요.\",\"price\":2000,\"status\":\"MATCHING\",\"createdAt\":\"2026-10-13T17:30:00\",\"photos\":[]}")))
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "400", description = "errandId가 숫자가 아닌 경우 400입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "VALIDATION_FAILED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"VALIDATION_FAILED\",\"message\":\"요청 값이 올바르지 않습니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "404", description = "심부름을 찾을 수 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"ERRAND_NOT_FOUND\",\"message\":\"심부름을 찾을 수 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @GetMapping("/{errandId}")
    public ResponseEntity<ErrandListResponseDto> getErrand(@Parameter(description = "등록된 글 ID", example = "1") @PathVariable Long errandId) {
        return ResponseEntity.ok(errandService.getErrand(errandId));
    }

    @Operation(summary = "일 수정", description = """
            ### 사용 방법
            본인이 작성한 MATCHING 상태의 글만 수정할 수 있습니다.
            변경할 필드만 보내면 됩니다. 생략한 categoryId·title·content·price는 기존 값을 유지합니다.
            content는 null이면 유지하고 빈 문자열이면 비웁니다. categoryId·title·price의 명시적 null은 허용하지 않습니다.
            보상 포인트가 바뀌면 보관액도 함께 조정합니다. 과거 보관 기록 없는 글은 이때 보관합니다.
            사용 가능액이 부족하면 글과 기존 보관액을 모두 유지합니다.

            ### 요청 예시
            ```json
            {"categoryId":1,"title":"편의점에서 생수 두 병 사다 주세요","content":"기숙사 입구에서 받을게요.","price":3000}
            ```

            ### 입력 조건
            제목은 공백이 아닌 최대 100자, 본문은 최대 10,000자이며 보상금은 0 이상 정수입니다.
            보상금 변경 시 보관 포인트도 함께 조정합니다.

            ### 성공
            204 No Content. 수정이 완료되었으며 응답 본문이 없는 것이 정상입니다.

            ### 오류
            - 400 VALIDATION_FAILED: 빈 제목, 길이 초과, 잘못된 JSON·타입 또는 허용하지 않는 null
            - 400 ERRAND_NOT_EDITABLE: MATCHING이 아닌 글
            - 401 UNAUTHORIZED: JWT 없음·만료·잘못된 토큰
            - 403 ERRAND_ACCESS_DENIED: 다른 사람이 작성한 글
            - 404 ERRAND_NOT_FOUND: 존재하지 않는 글
            - 404 CATEGORY_NOT_FOUND: 존재하지 않는 카테고리
            """)
    @ApiResponse(responseCode = "204", description = "성공: 일 수정", content = @Content)
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "400", description = "입력 검증 실패(VALIDATION_FAILED) 또는 MATCHING이 아닌 글(ERRAND_NOT_EDITABLE)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {@ExampleObject(name = "VALIDATION_FAILED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"VALIDATION_FAILED\",\"message\":\"요청 값이 올바르지 않습니다.\",\"path\":\"/api/errands/1\"}"), @ExampleObject(name = "ERRAND_NOT_EDITABLE", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"ERRAND_NOT_EDITABLE\",\"message\":\"현재 상태에서는 심부름을 수정하거나 삭제할 수 없습니다.\",\"path\":\"/api/errands/1\"}")}))
    @ApiResponse(responseCode = "404", description = "글(ERRAND_NOT_FOUND) 또는 카테고리(CATEGORY_NOT_FOUND)가 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {@ExampleObject(name = "ERRAND_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"ERRAND_NOT_FOUND\",\"message\":\"심부름을 찾을 수 없습니다.\",\"path\":\"/api/errands/1\"}"), @ExampleObject(name = "CATEGORY_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"CATEGORY_NOT_FOUND\",\"message\":\"카테고리를 찾을 수 없습니다.\",\"path\":\"/api/errands/1\"}")}))
    @ApiResponse(responseCode = "403", description = "해당 심부름에 접근할 권한이 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_ACCESS_DENIED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":403,\"code\":\"ERRAND_ACCESS_DENIED\",\"message\":\"해당 심부름에 접근할 권한이 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "409", description = "사용 가능 포인트 부족 또는 보관 상태 충돌(INSUFFICIENT_POINTS/POINT_HOLD_STATE_CONFLICT)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @PatchMapping("/{errandId}")
    public ResponseEntity<Void> updateErrand(
            @Parameter(description = "등록된 글 ID", example = "1") @PathVariable Long errandId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ErrandDto dto
    ) {
        errandService.updateErrand(errandId, principal.id(), dto);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "일 삭제", description = """
            ### 사용 방법
            본인이 작성한 MATCHING 상태의 글 ID를 입력합니다. 요청 본문은 필요하지 않습니다.
            예: DELETE /api/errands/1

            ### 성공
            204 No Content. 삭제가 완료되었으며 응답 본문이 없는 것이 정상입니다.

            ### 오류
            - 400 VALIDATION_FAILED: 숫자가 아닌 errandId
            - 400 ERRAND_NOT_EDITABLE: MATCHING이 아닌 글
            - 401 UNAUTHORIZED: JWT 없음·만료·잘못된 토큰
            - 403 ERRAND_ACCESS_DENIED: 다른 사람이 작성한 글
            - 404 ERRAND_NOT_FOUND: 존재하지 않거나 이미 삭제된 글
            """)
    @ApiResponse(responseCode = "204", description = "성공: 일 삭제", content = @Content)
    @ApiResponse(responseCode = "401", description = "인증이 필요한 요청입니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "UNAUTHORIZED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":401,\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요한 요청입니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "404", description = "심부름을 찾을 수 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_NOT_FOUND", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":404,\"code\":\"ERRAND_NOT_FOUND\",\"message\":\"심부름을 찾을 수 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "403", description = "해당 심부름에 접근할 권한이 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_ACCESS_DENIED", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":403,\"code\":\"ERRAND_ACCESS_DENIED\",\"message\":\"해당 심부름에 접근할 권한이 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "400", description = "현재 상태에서는 심부름을 수정하거나 삭제할 수 없습니다.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "ERRAND_NOT_EDITABLE", value = "{\"timestamp\":\"2026-10-13T17:30:00\",\"status\":400,\"code\":\"ERRAND_NOT_EDITABLE\",\"message\":\"현재 상태에서는 심부름을 수정하거나 삭제할 수 없습니다.\",\"path\":\"/api/errands/1\"}")))
    @ApiResponse(responseCode = "409", description = "포인트 보관 상태 충돌. 삭제와 보관 해제 모두 되돌림(POINT_HOLD_STATE_CONFLICT)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @DeleteMapping("/{errandId}")
    public ResponseEntity<Void> deleteErrand(
            @Parameter(description = "등록된 글 ID", example = "1") @PathVariable Long errandId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        errandService.deleteErrand(errandId, principal.id());
        return ResponseEntity.noContent().build();
    }
}
