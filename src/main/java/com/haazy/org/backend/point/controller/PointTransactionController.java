package com.haazy.org.backend.point.controller;

import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/points/me/transactions")
@RequiredArgsConstructor
@Tag(name = "마이페이지")
@SecurityRequirement(name = "bearerAuth")
public class PointTransactionController {

    private final PointTransactionRepository transactions;

    @GetMapping
    @Operation(summary = "내 포인트 거래 내역", description = """
            ### 사용 방법
            로그인 후 **Authorize**에 `accessToken`을 입력하고 실행합니다. 사용자 ID는 토큰에서 확인합니다.

            ### 응답
            내 포인트 거래를 최신순으로 반환합니다. `amount`가 양수면 적립, 음수면 차감입니다.
            `description`은 거래 사유이고 `createdAt`은 오프셋 없는 거래 시각입니다. 새 거래는 한국 시각을 사용합니다.
            과거 거래는 저장된 시각을 그대로 반환합니다. 내역이 없으면 `content`는 빈 배열입니다.
            """)
    @ApiResponse(responseCode = "200", description = "내 포인트 거래 내역과 페이지 정보 반환",
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(name = "포인트 거래 내역", value = """
                            {
                              "content": [
                                {
                                  "id": 2,
                                  "amount": -200,
                                  "description": "포인트 사용",
                                  "createdAt": "2026-11-03T17:30:00"
                                },
                                {
                                  "id": 1,
                                  "amount": 500,
                                  "description": "심부름 완료 보상",
                                  "createdAt": "2026-11-03T16:00:00"
                                }
                              ],
                              "number": 0,
                              "size": 20,
                              "totalElements": 2,
                              "totalPages": 1,
                              "first": true,
                              "last": true,
                              "numberOfElements": 2,
                              "empty": false
                            }
                            """)))
    @ApiResponse(responseCode = "400", description = "페이지 번호 또는 크기의 범위·형식 오류",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = "액세스 토큰이 없거나 만료되었거나 유효하지 않음",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Page<TransactionResponse> getMyTransactions(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Parameter(description = "페이지 번호. 첫 페이지는 0입니다.", example = "0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "페이지당 항목 수. 1~100개까지 조회할 수 있습니다.", example = "20")
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return transactions.findByUser_Id(principal.id(), pageable).map(TransactionResponse::from);
    }

    public record TransactionResponse(Long id, long amount, String description, LocalDateTime createdAt) {

        private static TransactionResponse from(PointTransaction transaction) {
            return new TransactionResponse(transaction.getId(), transaction.getAmount(),
                    transaction.getDescription(), transaction.getCreatedAt());
        }
    }
}
