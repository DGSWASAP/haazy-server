package com.haazy.org.backend.point.controller;

import com.haazy.org.backend.point.entity.PointTransaction;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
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
public class PointTransactionController {

    private final PointTransactionRepository transactions;

    @GetMapping
    @Operation(summary = "내 포인트 거래 내역", description = "최신순으로 조회합니다. 양수는 적립, 음수는 차감입니다.")
    public Page<TransactionResponse> getMyTransactions(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "0") @Min(0) int page,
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
