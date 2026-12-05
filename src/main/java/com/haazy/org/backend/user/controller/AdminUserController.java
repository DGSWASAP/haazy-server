package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.user.dto.AdminUserDto.CreateRequest;
import com.haazy.org.backend.user.dto.AdminUserDto.Response;
import com.haazy.org.backend.user.dto.AdminUserDto.SearchResult;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.user.service.AdminUserService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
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

@RestController
@RequestMapping("/auth/admin")
@RequiredArgsConstructor
@Tag(name = "관리자 사용자 관리", description = "관리자 등급의 JWT가 필요한 사용자 생성·조회·수정·삭제 API")
@SecurityRequirement(name = "bearerAuth")
public class AdminUserController {

    private final AdminUserService adminUserService;

    @PostMapping("/users")
    @Operation(summary = "사용자 생성", description = "**필수 값:** 요청 본문의 `email`, `password`, `name`, `nickname`, `grade`와 관리자 Bearer 토큰.\n\n관리자가 이메일, 비밀번호, 이름, 닉네임과 등급을 지정해 사용자를 만듭니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "사용자 생성 완료"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류"),
            @ApiResponse(responseCode = "401", description = "로그인 필요"),
            @ApiResponse(responseCode = "403", description = "관리자 권한 없음"),
            @ApiResponse(responseCode = "409", description = "이미 가입된 이메일")
    })
    public ResponseEntity<Response> create(@Valid @RequestBody CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminUserService.create(request));
    }

    @GetMapping("/users")
    @Operation(summary = "이메일로 사용자 검색",
            description = "활성 회원의 이메일에서 대소문자를 구분하지 않고 검색합니다. 이메일 순으로 최대 20명을 반환합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "일치하는 회원 목록"),
            @ApiResponse(responseCode = "400", description = "검색어 형식 오류"),
            @ApiResponse(responseCode = "401", description = "로그인 필요"),
            @ApiResponse(responseCode = "403", description = "관리자 권한 없음")
    })
    public ResponseEntity<List<SearchResult>> search(
            @Parameter(description = "검색할 이메일 일부. 공백을 제외해 2~254자.", example = "student")
            @RequestParam String email
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(adminUserService.searchByEmail(email));
    }

    @GetMapping("/users/{email}")
    @Operation(summary = "이메일로 사용자 조회", description = "**필수 값:** 경로 매개변수 `email`과 관리자 Bearer 토큰.\n\n관리자가 이메일에 해당하는 사용자 정보를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "사용자 정보 반환"),
            @ApiResponse(responseCode = "401", description = "로그인 필요"),
            @ApiResponse(responseCode = "403", description = "관리자 권한 없음"),
            @ApiResponse(responseCode = "404", description = "사용자를 찾을 수 없음")
    })
    public ResponseEntity<Response> getByEmail(
            @Parameter(name = "email", in = ParameterIn.PATH, required = true,
                    description = "조회할 사용자의 이메일", example = "user@example.com")
            @PathVariable String email
    ) {
        return ResponseEntity.ok(adminUserService.getByEmail(email));
    }

    @PatchMapping("/users/{email}")
    @Operation(summary = "사용자 정보 일부 수정", description = "**필수 값:** 경로 매개변수 `email`, 요청 본문, 관리자 Bearer 토큰. 본문의 `name`, `nickname`, `grade`는 모두 선택 값입니다.\n\n관리자가 변경할 필드만 보냅니다. 생략한 필드는 유지됩니다. 이름과 닉네임에 빈 문자열을 보내도 기존 값이 유지됩니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "수정된 사용자 정보 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류"),
            @ApiResponse(responseCode = "401", description = "로그인 필요"),
            @ApiResponse(responseCode = "403", description = "관리자 권한 없음"),
            @ApiResponse(responseCode = "404", description = "사용자를 찾을 수 없음")
    })
    public ResponseEntity<Response> update(
            @Parameter(name = "email", in = ParameterIn.PATH, required = true,
                    description = "수정할 사용자의 이메일", example = "user@example.com")
            @PathVariable String email,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "수정할 필드만 전송합니다. 빠진 필드는 기존 값을 유지합니다.",
                    required = true,
                    content = @Content(
                            schema = @Schema(implementation = UpdateRequest.class),
                            examples = @ExampleObject(value = "{\"nickname\": \"새 닉네임\"}")
                    )
            )
            @Valid @RequestBody UpdateRequest request
    ) {
        return ResponseEntity.ok(adminUserService.update(email, request));
    }

    @DeleteMapping("/users/{email}")
    @Operation(summary = "사용자 삭제", description = "**필수 값:** 경로 매개변수 `email`과 관리자 Bearer 토큰.\n\n관리자가 지정한 사용자를 삭제합니다. 현재 로그인한 관리자 본인은 삭제할 수 없습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "삭제 완료. 응답 본문은 없습니다."),
            @ApiResponse(responseCode = "401", description = "로그인 필요"),
            @ApiResponse(responseCode = "403", description = "관리자 권한 없음"),
            @ApiResponse(responseCode = "404", description = "사용자를 찾을 수 없음"),
            @ApiResponse(responseCode = "409", description = "관리자 본인 또는 포인트 보관·지급 대기 중인 회원 삭제 불가(SELF_DELETION_NOT_ALLOWED/USER_HAS_RESERVED_POINTS)")
    })
    public ResponseEntity<Void> delete(
            @Parameter(name = "email", in = ParameterIn.PATH, required = true,
                    description = "삭제할 사용자의 이메일", example = "user@example.com")
            @PathVariable String email,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        adminUserService.delete(email, principal.id());
        return ResponseEntity.noContent().build();
    }
}
