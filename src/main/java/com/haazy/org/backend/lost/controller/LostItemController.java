package com.haazy.org.backend.lost.controller;

import com.haazy.org.backend.lost.dto.LostItemDto.CreateRequest;
import com.haazy.org.backend.lost.dto.LostItemDto.CategoryResponse;
import com.haazy.org.backend.lost.dto.LostItemDto.Response;
import com.haazy.org.backend.lost.dto.LostItemDto.UpdateRequest;
import com.haazy.org.backend.lost.service.LostItemService;
import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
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

@RestController
@RequestMapping("/lost/items")
@RequiredArgsConstructor
@Tag(name = "분실물 찾기", description = "분실물·습득물 게시글, 작성자 완료 처리와 사진 첨부. 모든 요청에 Bearer JWT가 필요합니다.")
@SecurityRequirement(name = "bearerAuth")
public class LostItemController {

    private final LostItemService lostItemService;

    @GetMapping("/categories")
    @Operation(summary = "분실물 카테고리 조회", description = "게시글 작성·수정에 사용할 categoryId와 이름을 반환합니다.")
    @ApiResponse(responseCode = "200", description = "조회 완료",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = CategoryResponse.class))))
    public List<CategoryResponse> findCategories() {
        return lostItemService.findCategories();
    }

    @PostMapping
    @Operation(summary = "분실물·습득물 게시글 작성", description = "기존 JSON 요청으로 글을 먼저 작성한 뒤 반환된 id로 사진 첨부 API를 호출합니다. 작성 응답의 photos는 빈 배열입니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "작성 완료",
                    content = @Content(schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "400", description = "입력값이 잘못됨"),
            @ApiResponse(responseCode = "401", description = "인증 필요"),
            @ApiResponse(responseCode = "404", description = "카테고리 없음")
    })
    public ResponseEntity<Response> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody CreateRequest request
    ) {
        return ResponseEntity.status(201).body(lostItemService.create(principal.id(), request));
    }

    @GetMapping
    @Operation(summary = "분실물·습득물 게시글 목록 조회", description = "createdAt·id 내림차순 배열을 반환합니다. page는 0부터, size는 기본 20·최대 100입니다. 같은 size로 page를 1씩 늘리고 배열 길이가 size보다 작으면 종료합니다. 사진은 메타데이터만 포함하며 없으면 photos: []입니다. 사진 바이트는 각 url에서 Bearer 인증으로 조회합니다.")
    @ApiResponse(responseCode = "200", description = "조회 완료",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = Response.class))))
    public List<Response> findAll(@RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        return lostItemService.findAll(page, size);
    }

    @GetMapping("/{id}")
    @Operation(summary = "분실물·습득물 게시글 상세 조회", description = "statusLabel·completedAt과 사진 메타데이터 photos를 포함합니다. 삭제한 사진은 제외되며 사진이 없으면 photos: []입니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 완료",
                    content = @Content(schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public Response findById(@PathVariable Long id) {
        return lostItemService.findById(id);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "분실물·습득물 게시글 수정", description = "작성자만 수정할 수 있습니다. occurredTime과 characteristics는 생략하거나 null로 보내면 기존 값이 지워집니다. COMPLETED·CLOSED 상태에서는 LOST/FOUND 유형을 변경할 수 없습니다. 같은 유형의 내용 수정과 사진 추가·삭제는 가능합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "수정 완료",
                    content = @Content(schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "400", description = "입력값이 잘못됨"),
            @ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @ApiResponse(responseCode = "404", description = "게시글 또는 카테고리 없음"),
            @ApiResponse(responseCode = "409", description = "완료·종료 후 유형 변경 불가(LOST_ITEM_STATE_CONFLICT)",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    })
    public Response update(
            @PathVariable Long id,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody UpdateRequest request
    ) {
        return lostItemService.update(id, principal.id(), request);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "분실물·습득물 게시글 삭제", description = "작성자만 삭제할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "삭제 완료"),
            @ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public ResponseEntity<Void> delete(
            @PathVariable Long id,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        lostItemService.delete(id, principal.id());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/complete")
    @Operation(summary = "분실물 찾음·습득물 반환 완료", description = "게시글 작성자만 완료할 수 있습니다. 요청 본문은 없습니다. LOST의 statusLabel은 찾았어요, FOUND는 반환 완료이며 status는 모두 COMPLETED입니다. 같은 완료를 재요청해도 최초 completedAt을 유지합니다. CLOSED는 완료할 수 없습니다. 포인트는 지급하지 않습니다. 완료 후 내용·사진 수정과 삭제는 가능하지만 LOST/FOUND 유형은 바꿀 수 없습니다.")
    @ApiResponse(responseCode = "200", description = "완료된 게시글. statusLabel·completedAt·photos 포함",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class)))
    @ApiResponse(responseCode = "401", description = "유효한 Bearer JWT 필요",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "작성자가 아님(LOST_ITEM_ACCESS_DENIED)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "게시글 없음(LOST_ITEM_NOT_FOUND)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "CLOSED 상태에서는 완료할 수 없음(LOST_ITEM_STATE_CONFLICT)",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
    public Response complete(@PathVariable Long id, @AuthenticationPrincipal JwtPrincipal principal) {
        return lostItemService.complete(id, principal.id());
    }
}
