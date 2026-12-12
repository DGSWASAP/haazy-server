package com.haazy.org.backend.user.dto;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class UserProfileDto {

    public static final String PASSWORD_PATTERN = "^(?=.*[A-Za-z])(?=.*\\d)(?=.*[!@#$%^&*(),.?\":{}|<>_+\\-=/;'\\[\\]\\\\`~]).+$";
    public static final String AVATAR_IDS_PATTERN = "default|star|heart|clover";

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
            long pointBalance,
            @Schema(description = "앱에 포함된 기본 프로필 이미지 식별값", allowableValues = {"default", "star", "heart", "clover"})
            String avatarId,
            @Schema(description = "자기소개. 없으면 빈 문자열", maxLength = 500)
            String introduction,
            @Schema(description = "본인이 수행자로 참여해 COMPLETED 상태가 된 심부름 수")
            long completedErrandCount,
            @Schema(description = "현재 존재하는 본인 커뮤니티 게시글 수. 댓글·심부름·분실물 제외")
            long communityPostCount,
            Permissions permissions
    ) {
        public static Response from(User user, long pointBalance, long completedErrandCount, long communityPostCount) {
            return new Response(user.getId(), user.getEmail(), user.getName(), user.getNickname(),
                    user.getGrade().name(), user.getCreatedAt(), pointBalance, user.getAvatarId(),
                    user.getIntroduction(), completedErrandCount, communityPostCount,
                    new Permissions(user.getGrade() == UserGrade.ADMIN,user.getGrade() == UserGrade.ADMIN));
        }
    }

    @Schema(name = "UserProfilePermissions", description = "서버가 현재 회원 등급으로 계산한 권한. 클라이언트가 수정할 수 없습니다.")
    public record Permissions(
            @Schema(description = "관리자 회원 관리 API 사용 권한. 서버의 실제 권한 검사는 별도로 유지됩니다.")
            boolean canManageUsers,
            @Schema(description = "심부름 검토 목록 조회·최종 판정 권한") boolean canReviewErrands) {}

    @Schema(name = "UserProfileUpdateRequest")
    public record UpdateRequest(
            @Schema(description = "변경할 이름. 생략하면 유지하며 공백만 입력할 수 없습니다.", example = "홍길동")
            @Size(max = 30)
            @Pattern(regexp = "(?s).*\\S.*", message = "이름은 공백만 입력할 수 없습니다.")
            String name,
            @Schema(description = "변경할 닉네임. 생략하면 유지하며 공백만 입력할 수 없습니다.", example = "새별명")
            @Size(max = 30)
            @Pattern(regexp = "(?s).*\\S.*", message = "닉네임은 공백만 입력할 수 없습니다.")
            String nickname,
            @Pattern(regexp = AVATAR_IDS_PATTERN, message = "이미지는 default, star, heart, clover 중 하나여야 합니다.")
            @Schema(description = "기본 프로필 이미지 ID. 생략 또는 null이면 유지", allowableValues = {"default", "star", "heart", "clover"})
            String avatarId,
            @Size(max = 500)
            @Schema(description = "자기소개. 생략 또는 null이면 유지, 빈 문자열이면 삭제. 앞뒤 공백 제거", maxLength = 500)
            String introduction
    ) {
    }

    @Schema(name = "UserPasswordChangeRequest")
    public record PasswordChangeRequest(
            @Schema(description = "현재 계정 비밀번호. JWT 인증과 별도로 확인합니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(max = 72) String currentPassword,
            @Schema(description = "새 비밀번호. 8~72자, UTF-8 72바이트 이하이며 영문·숫자·특수문자를 각각 포함해야 합니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(min = 8, max = 72)
            @Pattern(
                    regexp = PASSWORD_PATTERN,
                    message = "비밀번호는 영문, 숫자, 특수문자를 각각 1개 이상 포함해야 합니다."
            )
            String newPassword
    ) {
    }
}
