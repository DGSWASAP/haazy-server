package com.haazy.org.backend.lost.controller;

import com.haazy.org.backend.lost.dto.LostItemDto.CreateRequest;
import com.haazy.org.backend.lost.dto.LostItemDto.CategoryResponse;
import com.haazy.org.backend.lost.dto.LostItemDto.Response;
import com.haazy.org.backend.lost.dto.LostItemDto.UpdateRequest;
import com.haazy.org.backend.lost.service.LostItemService;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/lost/items")
@RequiredArgsConstructor
@Tag(name = "분실물 찾기", description = "분실물·습득물 게시글 CRUD. 모든 요청에 Bearer JWT가 필요합니다.")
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
    @Operation(summary = "분실물·습득물 게시글 작성")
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
    @Operation(summary = "분실물·습득물 게시글 전체 조회", description = "최신 게시글부터 반환합니다.")
    @ApiResponse(responseCode = "200", description = "조회 완료",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = Response.class))))
    public List<Response> findAll() {
        return lostItemService.findAll();
    }

    @GetMapping("/{id}")
    @Operation(summary = "분실물·습득물 게시글 상세 조회")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 완료",
                    content = @Content(schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public Response findById(@PathVariable Long id) {
        return lostItemService.findById(id);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "분실물·습득물 게시글 수정", description = "작성자만 수정할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "수정 완료",
                    content = @Content(schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "400", description = "입력값이 잘못됨"),
            @ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @ApiResponse(responseCode = "404", description = "게시글 또는 카테고리 없음")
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
}
