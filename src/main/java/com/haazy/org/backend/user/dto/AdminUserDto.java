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

    public record CreateRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank
            @Size(min = 8, max = 72)
            @Schema(example = "Password1!")
            @Pattern(
                    regexp = "^(?=.*[A-Za-z])(?=.*\\d)(?=.*[!@#$%^&*(),.?\":{}|<>_+\\-=/;'\\[\\]\\\\`~]).+$",
                    message = "비밀번호는 영문, 숫자, 특수문자를 각각 1개 이상 포함해야 합니다."
            )
            String password,
            @NotBlank @Size(max = 30) String name,
            @NotBlank @Size(max = 30) String nickname,
            @NotNull UserGrade grade
    ) {
    }

    public record UpdateRequest(
            @Size(max = 30) String name,
            @Size(max = 30) String nickname,
            UserGrade grade
    ) {
    }

    public record Response(
            Long id,
            String email,
            String name,
            String nickname,
            String grade,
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
