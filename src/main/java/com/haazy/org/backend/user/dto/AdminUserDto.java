package com.haazy.org.backend.user.dto;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class AdminUserDto {

    private AdminUserDto() {
    }

    @Schema(name = "AdminUserCreateRequest", description = "관리자가 새 사용자를 만들 때 필요한 값")
    public record CreateRequest(
            @Schema(description = "새 사용자의 이메일. 최대 254자이며 중복될 수 없습니다.", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank
            @Size(min = 8, max = 72)
            @Schema(description = "초기 비밀번호. 8~72자, UTF-8 72바이트 이하이며 영문, 숫자, 특수문자를 각각 1개 이상 포함해야 합니다.", example = "Password1!", requiredMode = Schema.RequiredMode.REQUIRED)
            @Pattern(
                    regexp = "^(?=.*[A-Za-z])(?=.*\\d)(?=.*[!@#$%^&*(),.?\":{}|<>_+\\-=/;'\\[\\]\\\\`~]).+$",
                    message = "비밀번호는 영문, 숫자, 특수문자를 각각 1개 이상 포함해야 합니다."
            )
            String password,
            @Schema(description = "이름. 최대 30자입니다.", example = "홍길동", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(max = 30) String name,
            @Schema(description = "닉네임. 최대 30자입니다.", example = "길동", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(max = 30) String nickname,
            @Schema(description = "사용자 등급. BRONZE, SILVER, GOLD, VIP, ADMIN 중 하나입니다.", example = "BRONZE", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull UserGrade grade
    ) {
    }

    @Schema(name = "AdminUserUpdateRequest", description = "관리자가 수정할 값만 선택해서 보내는 요청")
    public record UpdateRequest(
            @Schema(description = "변경할 이름. 생략하거나 빈 문자열이면 기존 값을 유지합니다. 최대 30자입니다.", example = "홍길동", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
            @Size(max = 30) String name,
            @Schema(description = "변경할 닉네임. 생략하거나 빈 문자열이면 기존 값을 유지합니다. 최대 30자입니다.", example = "길동", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
            @Size(max = 30) String nickname,
            @Schema(description = "변경할 등급. 생략하면 기존 값을 유지합니다.", example = "SILVER", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
            UserGrade grade
    ) {
    }

    @Schema(name = "AdminUserSearchResult", description = "이메일 검색 결과")
    public record SearchResult(Long id, String email, String name) {
        public static SearchResult from(User user) {
            return new SearchResult(user.getId(), user.getEmail(), user.getName());
        }
    }

    @Schema(name = "AdminUserResponse", description = "관리자 사용자 조회·생성·수정 결과")
    public record Response(
            @Schema(description = "사용자 ID")
            Long id,
            @Schema(description = "이메일")
            String email,
            @Schema(description = "이름")
            String name,
            @Schema(description = "닉네임")
            String nickname,
            @Schema(description = "등급", example = "BRONZE")
            String grade,
            @Schema(description = "가입 시각")
            LocalDateTime createdAt
    ) {
        public static Response from(User user) {
            return new Response(
                    user.getId(),
                    user.getEmail(),
                    user.getName(),
                    user.getNickname(),
                    user.getGrade().name(),
                    user.getCreatedAt()
            );
        }
    }
}
