package com.haazy.org.backend.user.dto;

import com.haazy.org.backend.user.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class UserDto {

    private UserDto() {
    }

    public record SignupRequest(
            @NotBlank @Size(max = 16) String userId,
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

    public record SignupResponse(
            Long id,
            String userId,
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
            @NotBlank String userId,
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
