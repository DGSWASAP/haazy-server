package com.haazy.org.backend.point.controller;

import com.haazy.org.backend.point.service.AdminPointService;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

@RestController
@RequestMapping("/auth/admin/users")
@RequiredArgsConstructor
@Tag(name = "관리자 사용자 관리")
@SecurityRequirement(name = "bearerAuth")
public class AdminPointController {

    private final AdminPointService points;

    @PostMapping("/{userId}/points")
    @Operation(summary = "회원 포인트 충전",
            description = "선택한 활성 회원의 포인트 원장에 적립합니다. 동일한 요청 ID, 회원과 금액으로 재시도하면 한 번만 반영합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "충전 완료 또는 같은 충전 요청의 재시도"),
            @ApiResponse(responseCode = "400", description = "금액 또는 요청 ID 오류"),
            @ApiResponse(responseCode = "401", description = "로그인 필요"),
            @ApiResponse(responseCode = "403", description = "관리자 권한 없음"),
            @ApiResponse(responseCode = "404", description = "활성 회원을 찾을 수 없음"),
            @ApiResponse(responseCode = "409", description = "같은 요청 ID의 기존 충전과 대상 또는 금액이 다름")
    })
    public ResponseEntity<Void> charge(
            @PathVariable @Positive long userId,
            @Valid @RequestBody ChargeRequest request,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        points.charge(principal.id(), userId, request.amount(), request.requestId());
        return ResponseEntity.noContent().build();
    }

    @Schema(name = "AdminPointChargeRequest")
    public record ChargeRequest(
            @Schema(example = "500")
            @JsonDeserialize(using = ChargeAmountDeserializer.class)
            @NotNull @Positive Integer amount,
            @NotNull UUID requestId
    ) {
    }

    public static final class ChargeAmountDeserializer extends ValueDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) {
            // Reject fractional values before Jackson can truncate them.
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return context.reportInputMismatch(Integer.class, "충전 금액은 JSON 정수여야 합니다.");
            }
            return parser.getIntValue();
        }
    }
}
