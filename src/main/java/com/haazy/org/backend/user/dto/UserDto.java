package com.haazy.org.backend.user.dto;

import com.fasterxml.jackson.annotation.JsonAlias;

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
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 128)
            @Schema(description = "이메일 인증 완료 후 받은 일회용 가입 토큰")
            String emailVerificationToken,
            @NotBlank
            @Size(min = 8, max = 72)
            @Schema(example = "Password1!")
            @Pattern(
                    regexp = "^(?=.*[A-Za-z])(?=.*\\d)(?=.*[!@#$%^&*(),.?\":{}|<>_+\\-=/;'\\[\\]\\\\`~]).+$",
                    message = "비밀번호는 영문, 숫자, 특수문자를 각각 1개 이상 포함해야 합니다."
            )
            String password,
            @NotBlank @Size(max = 30) String name,
            @NotBlank @Size(max = 30) String nickname
    ) {
    }

    public record EmailVerificationSendRequest(
            @NotBlank @Email @Size(max = 254) String email
    ) {
    }

    public record EmailVerificationConfirmRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Pattern(regexp = "^\\d{6}$", message = "인증번호는 숫자 6자리입니다.") String code
    ) {
    }

    public record EmailVerificationConfirmResponse(
            String verificationToken,
            long expiresIn
    ) {
    }

    public record GoogleLoginRequest(
            @NotBlank @Size(max = 8192)
            @Schema(description = "Google Identity Services에서 받은 credential (ID token)")
            String googleIdToken
    ) {
    }

    public record NaverLoginRequest(
            @NotBlank @Size(max = 8192)
            @Schema(description = "네이버 Android/iOS SDK에서 받은 access token")
            String naverAccessToken
    ) {
    }

    public record SignupResponse(
            Long id,
            String email,
            String name,
            String nickname,
            String grade,
            LocalDateTime createdAt
    ) {
        public static SignupResponse from(User user) {
            return new SignupResponse(
                    user.getId(),
                    user.getUserId(),
                    user.getName(),
                    user.getNickname(),
                    user.getGrade(),
                    user.getCreatedAt()
            );
        }
    }

    public record RegistrationStatusResponse(
            boolean registered
    ) {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 254)
            @JsonAlias("userId")
            @Schema(description = "가입한 이메일. 기존 계정은 기존 아이디로 로그인할 수 있습니다.")
            String email,
            @NotBlank @Schema(example = "Password1!") String password
    ) {
    }

    public record TokenResponse(
            String accessToken,
            String tokenType,
            long expiresIn
    ) {
    }
}
