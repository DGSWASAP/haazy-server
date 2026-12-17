package com.haazy.org.backend.user.dto;

import com.haazy.org.backend.user.service.WithdrawalPreviewService.Blocker;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.util.List;

public final class WithdrawalDto {

    private WithdrawalDto() {}

    @Schema(name = "WithdrawalPreview")
    public record Preview(
            @Schema(description = "탈퇴 시 소멸하는 포인트 원장 잔액", example = "100") long pointBalance,
            @Schema(description = "확정 시 취소할 모집 수") int matchingCount,
            @Schema(description = "확정 시 철회할 대기 신청 수") int pendingApplicationCount,
            @Schema(description = "탈퇴를 차단하는 항목. 없으면 빈 배열") List<Blocker> blockers,
            @Schema(description = "차단 사유가 없을 때만 발급하는 5분 유효 확인 토큰", nullable = true)
                    String confirmationToken) {}

    @Schema(name = "WithdrawalConfirmationRequest")
    public record ConfirmRequest(
            @JsonDeserialize(using = ConsentDeserializer.class)
                    @Schema(
                            example = "true",
                            requiredMode = Schema.RequiredMode.REQUIRED,
                            description = "회원 탈퇴와 조회한 포인트 잔액 소멸에 대한 명시적 동의")
                    Boolean consent,
            @NotBlank @Size(max = 1024) @Schema(description = "같은 로그인 세션으로 탈퇴 사전 조회에서 발급받은 확인 토큰")
                    String confirmationToken) {}

    public static final class ConsentDeserializer extends ValueDeserializer<Boolean> {
        @Override
        public Boolean deserialize(JsonParser parser, DeserializationContext context) {
            JsonToken token = parser.currentToken();
            if (token == JsonToken.VALUE_TRUE || token == JsonToken.VALUE_FALSE) {
                return token == JsonToken.VALUE_TRUE;
            }
            return context.reportInputMismatch(Boolean.class, "탈퇴 동의는 JSON 불리언이어야 합니다.");
        }
    }
}
