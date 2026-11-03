package com.haazy.org.backend.user.dto;

import com.haazy.org.backend.user.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class UserDto {

    private UserDto() {
    }

    public record SignupRequest(
            @Schema(description = "가입할 이메일. 인증을 완료한 이메일과 같아야 합니다.", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank
            @Email
            @Size(max = 254)
            @Pattern(
                    regexp = "^[^@\\s]+@dgsw\\.hs\\.kr$",
                    flags = Pattern.Flag.CASE_INSENSITIVE,
                    message = "@dgsw.hs.kr 이메일만 사용할 수 있습니다."
            )
            String email,
            @NotBlank @Size(max = 128)
            @Schema(description = "이메일 인증 완료 후 받은 일회용 가입 토큰. 유효 시간은 15분입니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            String emailVerificationToken,
            @NotBlank
            @Size(min = 8, max = 72)
            @Schema(description = "비밀번호. 8~72자이며 영문, 숫자, 특수문자를 각각 1개 이상 포함해야 합니다.", example = "Password1!", requiredMode = Schema.RequiredMode.REQUIRED)
            @Pattern(
                    regexp = "^(?=.*[A-Za-z])(?=.*\\d)(?=.*[!@#$%^&*(),.?\":{}|<>_+\\-=/;'\\[\\]\\\\`~]).+$",
                    message = "비밀번호는 영문, 숫자, 특수문자를 각각 1개 이상 포함해야 합니다."
            )
            String password,
            @Schema(description = "이름. 공백만 입력할 수 없으며 최대 30자입니다.", example = "홍길동", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(max = 30) String name,
            @Schema(description = "닉네임. 공백만 입력할 수 없으며 최대 30자입니다.", example = "길동", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Size(max = 30) String nickname
    ) {
    }

    public record EmailVerificationSendRequest(
            @Schema(description = "인증번호를 받을 미가입 이메일. 최대 254자입니다.", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank
            @Email
            @Size(max = 254)
            @Pattern(
                    regexp = "^[^@\\s]+@dgsw\\.hs\\.kr$",
                    flags = Pattern.Flag.CASE_INSENSITIVE,
                    message = "@dgsw.hs.kr 이메일만 사용할 수 있습니다."
            )
            String email
    ) {
    }

    public record EmailVerificationConfirmRequest(
            @Schema(description = "인증번호를 받은 이메일. 최대 254자입니다.", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank
            @Email
            @Size(max = 254)
            @Pattern(
                    regexp = "^[^@\\s]+@dgsw\\.hs\\.kr$",
                    flags = Pattern.Flag.CASE_INSENSITIVE,
                    message = "@dgsw.hs.kr 이메일만 사용할 수 있습니다."
            )
            String email,
            @Schema(description = "이메일로 받은 숫자 6자리 인증번호. 발송 후 1분 안에 입력해야 합니다.", example = "123456", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank @Pattern(regexp = "^\\d{6}$", message = "인증번호는 숫자 6자리입니다.") String code
    ) {
    }

    public record EmailVerificationConfirmResponse(
            @Schema(description = "회원가입 요청에 사용할 일회용 토큰")
            String verificationToken,
            @Schema(description = "토큰 유효 시간(초)", example = "900")
            long expiresIn
    ) {
    }

    public record GoogleLoginRequest(
            @NotBlank @Size(max = 8192)
            @Schema(description = "Google Identity Services에서 받은 ID 토큰. 최대 8192자입니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            String googleIdToken
    ) {
    }

    public record NaverLoginRequest(
            @NotBlank @Size(max = 8192)
            @Schema(description = "네이버 Android/iOS SDK에서 받은 액세스 토큰. 최대 8192자입니다.", requiredMode = Schema.RequiredMode.REQUIRED)
            String naverAccessToken
    ) {
    }

    public record SignupResponse(
            @Schema(description = "생성된 사용자 ID")
            Long id,
            @Schema(description = "가입 이메일")
            String email,
            @Schema(description = "이름")
            String name,
            @Schema(description = "닉네임")
            String nickname,
            @Schema(description = "사용자 등급", example = "BRONZE")
            String grade,
            @Schema(description = "가입 시각")
            LocalDateTime createdAt
    ) {
        public static SignupResponse from(User user) {
            return new SignupResponse(
                    user.getId(),
                    user.getEmail(),
                    user.getName(),
                    user.getNickname(),
                    user.getGrade().name(),
                    user.getCreatedAt()
            );
        }
    }

    public record RegistrationStatusResponse(
            @Schema(description = "해당 이메일의 가입 여부")
            boolean registered
    ) {
    }

    public record LoginRequest(
            @NotBlank @Email @Size(max = 254)
            @Schema(description = "가입한 이메일. 최대 254자입니다.", example = "user@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
            String email,
            @NotBlank
            @Schema(description = "계정 비밀번호", example = "Password1!", requiredMode = Schema.RequiredMode.REQUIRED)
            String password
    ) {
    }

    public record RefreshTokenRequest(
            @Pattern(regexp = "[A-Za-z0-9_-]{43}")
            @NotBlank
            String refreshToken
    ) {
    }

    public record TokenResponse(
            @Schema(description = "API 요청의 Authorization 헤더에 사용할 JWT 액세스 토큰")
            String accessToken,
            @Schema(description = "토큰 종류", example = "Bearer")
            String tokenType,
            @Schema(description = "토큰 유효 시간(초)", example = "3600")
            long expiresIn,
            @Schema(description = "액세스 토큰 갱신에 사용할 리프레시 토큰")
            String refreshToken
    ) {
    }
}
