package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.security.AuthRequestLimiter;
import com.haazy.org.backend.user.dto.UserProfileDto;
import com.haazy.org.backend.user.service.EmailNormalizer;
import com.haazy.org.backend.user.service.PasswordResetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth/user/password-reset")
@RequiredArgsConstructor
@SecurityRequirements
public class PasswordResetController {
    private static final String SCHOOL_EMAIL = "^[^@\\s]+@dgsw\\.hs\\.kr$";
    private final PasswordResetService resets;
    private final AuthRequestLimiter limiter;

    public record SendRequest(@NotBlank @Email @Size(max = 254) @Pattern(regexp = SCHOOL_EMAIL) String email) {
        public SendRequest {
            if (email != null) email = EmailNormalizer.normalize(email);
        }

        @Override
        public String toString() {
            return "SendRequest[redacted]";
        }
    }

    public record ConfirmRequest(@NotBlank @Email @Size(max = 254) @Pattern(regexp = SCHOOL_EMAIL) String email,
            @NotNull @Pattern(regexp = "[0-9a-f]{32}") String code,
            @NotBlank @Size(min = 8, max = 72) @Pattern(regexp = UserProfileDto.PASSWORD_PATTERN) String newPassword) {
        public ConfirmRequest {
            if (email != null) email = EmailNormalizer.normalize(email);
        }

        @Override
        public String toString() {
            return "ConfirmRequest[redacted]";
        }
    }

    @PostMapping("/send")
    @Operation(summary = "학교 이메일 비밀번호 재설정 요청")
    public ResponseEntity<Void> send(@Valid @RequestBody SendRequest body, HttpServletRequest request) {
        if (limiter.allowResetSend(request, body.email())) resets.request(body.email());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/confirm")
    @Operation(summary = "복구 코드로 비밀번호 변경 및 기존 세션 종료")
    public ResponseEntity<Void> confirm(@Valid @RequestBody ConfirmRequest body, HttpServletRequest request) {
        limiter.checkResetConfirm(request, body.email());
        resets.reset(body.email(), body.code(), body.newPassword());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
