package com.haazy.org.backend.community.controller;

import com.haazy.org.backend.community.dto.CommunityPostDto.CreateRequest;
import com.haazy.org.backend.community.dto.CommunityPostDto.Response;
import com.haazy.org.backend.community.dto.CommunityPostDto.UpdateRequest;
import com.haazy.org.backend.community.service.CommunityPostService;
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
import org.springframework.http.CacheControl;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/community/posts")
@RequiredArgsConstructor
@Tag(name = "커뮤니티 게시글", description = "게시글 작성·조회·수정·삭제. 모든 요청에 Bearer JWT가 필요합니다.")
public class CommunityPostController {

    private final CommunityPostService communityPostService;

    @PostMapping
    @Operation(summary = "게시글 작성", description = "로그인한 사용자를 작성자로 저장합니다. categoryId에는 존재하는 카테고리 ID를 입력합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "작성 완료",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "400", description = "필수 입력값이 없거나 형식이 잘못됨"),
            @ApiResponse(responseCode = "401", description = "인증 필요"),
            @ApiResponse(responseCode = "404", description = "카테고리 없음")
    })
    public ResponseEntity<Response> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody CreateRequest request
    ) {
        return ResponseEntity.status(201).body(communityPostService.create(principal.id(), request));
    }

    @PostMapping(value = "/with-photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "사진과 함께 게시글 작성",
            description = "post(JSON)와 photos(JPEG/PNG 1~5장, 합계 5MiB 이하)를 함께 받습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "게시글과 사진 저장 완료"),
            @ApiResponse(responseCode = "400", description = "게시글 또는 사진 입력 오류"),
            @ApiResponse(responseCode = "401", description = "인증 필요"),
            @ApiResponse(responseCode = "404", description = "카테고리 없음"),
            @ApiResponse(responseCode = "413", description = "요청 크기 초과")
    })
    public ResponseEntity<Response> createWithPhotos(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestPart("post") CreateRequest request,
            @RequestPart("photos") List<MultipartFile> photos
    ) {
        return ResponseEntity.status(201)
                .body(communityPostService.createWithPhotos(principal.id(), request, photos));
    }

    @GetMapping(value = "/{id}/photos/{photoId}", produces = MediaType.IMAGE_JPEG_VALUE)
    @Operation(summary = "게시글 사진 조회", description = "Bearer 인증 후 게시글의 정제된 JPEG를 반환합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "정제된 JPEG",
                    content = @Content(mediaType = "image/jpeg",
                            schema = @Schema(type = "string", format = "binary"))),
            @ApiResponse(responseCode = "401", description = "인증 필요"),
            @ApiResponse(responseCode = "404", description = "해당 게시글의 사진 없음")
    })
    public ResponseEntity<byte[]> photo(@PathVariable Long id, @PathVariable Long photoId) {
        byte[] bytes = communityPostService.photo(id, photoId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .contentLength(bytes.length).body(bytes);
    }

    @GetMapping
    @Operation(summary = "게시글 목록 조회", description = "최신순 배열을 반환합니다. page는 0부터, size는 기본 20·최대 100입니다. 같은 size로 page를 1씩 늘리고 배열 길이가 size보다 작으면 종료합니다.")
    @ApiResponse(responseCode = "200", description = "조회 완료",
            content = @Content(mediaType = "application/json",
                    array = @ArraySchema(schema = @Schema(implementation = Response.class))))
    public List<Response> findAll(@RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        return communityPostService.findAll(page, size);
    }

    @GetMapping("/{id}")
    @Operation(summary = "게시글 상세 조회")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 완료",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public Response findById(@PathVariable Long id) {
        return communityPostService.findById(id);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "게시글 수정", description = "작성자만 제목과 내용을 수정할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "수정 완료",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = Response.class))),
            @ApiResponse(responseCode = "400", description = "제목 또는 내용이 잘못됨"),
            @ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public Response update(
            @PathVariable Long id,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody UpdateRequest request
    ) {
        return communityPostService.update(id, principal.id(), request);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "게시글 삭제", description = "작성자만 삭제할 수 있습니다. 댓글·대댓글·좋아요·사진도 함께 삭제됩니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "삭제 완료"),
            @ApiResponse(responseCode = "403", description = "작성자가 아님"),
            @ApiResponse(responseCode = "404", description = "게시글 없음")
    })
    public ResponseEntity<Void> delete(
            @PathVariable Long id,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        communityPostService.delete(id, principal.id());
        return ResponseEntity.noContent().build();
    }
}
