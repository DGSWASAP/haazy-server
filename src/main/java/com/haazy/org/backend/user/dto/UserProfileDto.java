package com.haazy.org.backend.user.dto;

import com.haazy.org.backend.user.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class UserProfileDto {

    private UserProfileDto() {
    }

    @Schema(name = "UserProfileResponse")
    public record Response(
            Long id,
            String email,
            String name,
            String nickname,
            @Schema(description = "회원 등급. 일반 회원은 변경할 수 없습니다.") String grade,
            LocalDateTime createdAt,
            @Schema(description = "포인트 적립·차감 내역을 합산한 현재 잔액. 거래 내역이 없으면 0입니다.", example = "3800")
            long pointBalance
    ) {
        public static Response from(User user, long pointBalance) {
            return new Response(user.getId(), user.getEmail(), user.getName(), user.getNickname(),
                    user.getGrade().name(), user.getCreatedAt(), pointBalance);
        }
    }

    @Schema(name = "UserProfileUpdateRequest")
    public record UpdateRequest(
            @Schema(description = "변경할 이름. 생략하면 유지하며 공백만 입력할 수 없습니다.", example = "홍길동")
            @Size(max = 30)
            @Pattern(regexp = "(?s).*\\S.*", message = "이름은 공백만 입력할 수 없습니다.")
            String name,
            @Schema(description = "변경할 닉네임. 생략하면 유지하며 공백만 입력할 수 없습니다.", example = "새별명")
            @Size(max = 30)
            @Pattern(regexp = "(?s).*\\S.*", message = "닉네임은 공백만 입력할 수 없습니다.")
            String nickname
    ) {
    }

    @Schema(name = "UserPasswordChangeRequest")
    public record PasswordChangeRequest(
            @Schema(description = "현재 계정 비밀번호. JWT 인증과 별도로 확인합니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(max = 72) String currentPassword,
            @Schema(description = "새 비밀번호. 8~72자, UTF-8 72바이트 이하이며 영문·숫자·특수문자를 각각 포함해야 합니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(min = 8, max = 72)
            @Pattern(
                    regexp = "^(?=.*[A-Za-z])(?=.*\\d)(?=.*[!@#$%^&*(),.?\":{}|<>_+\\-=/;'\\[\\]\\\\`~]).+$",
                    message = "비밀번호는 영문, 숫자, 특수문자를 각각 1개 이상 포함해야 합니다."
            )
            String newPassword
    ) {
    }
}
