package com.haazy.org.backend.user.dto;

import com.haazy.org.backend.user.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public class UserDto {

    private UserDto() {
    }

    public record SignupRequest(
            @NotBlank @Size(max = 50) String loginId,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 50) String name,
            @NotBlank @Size(max = 50) String nickname,
            @Size(max = 255) String profileImg
    ) {
    }

    public record SignupResponse(
            Long id,
            String loginId,
            String name,
            String nickname,
            String profileImg,
            String grade,
            LocalDateTime createdAt
    ) {
        public static SignupResponse from(User user) {
            return new SignupResponse(
                    user.getId(),
                    user.getLoginId(),
                    user.getName(),
                    user.getNickname(),
                    user.getProfileImg(),
                    user.getGrade(),
                    user.getCreatedAt()
            );
        }
    }

    public record LoginRequest(
            @NotBlank String loginId,
            @NotBlank String password
    ) {
    }

    public record TokenResponse(
            String accessToken,
            String tokenType,
            long expiresIn
    ) {
    }
}
