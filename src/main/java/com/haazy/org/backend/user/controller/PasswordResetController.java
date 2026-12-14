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

    public record VerifyRequest(@NotBlank @Email @Size(max = 254) @Pattern(regexp = SCHOOL_EMAIL) String email,
            @NotNull @Pattern(regexp = "[0-9]{6}") String code) {
        public VerifyRequest {
            if (email != null) email = EmailNormalizer.normalize(email);
        }

        @Override
        public String toString() {
            return "VerifyRequest[redacted]";
        }
    }

    public record VerifyResponse(String resetToken, int expiresIn) {
        @Override
        public String toString() {
            return "VerifyResponse[redacted]";
        }
    }

    public record CompleteRequest(@NotBlank @Email @Size(max = 254) @Pattern(regexp = SCHOOL_EMAIL) String email,
            @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String resetToken,
            @NotBlank @Size(min = 8, max = 72) @Pattern(regexp = UserProfileDto.PASSWORD_PATTERN) String newPassword) {
        public CompleteRequest {
            if (email != null) email = EmailNormalizer.normalize(email);
        }

        @Override
        public String toString() {
            return "CompleteRequest[redacted]";
        }
    }

    @PostMapping("/otp/send")
    @Operation(summary = "학교 이메일로 비밀번호 재설정용 6자리 코드 요청")
    public ResponseEntity<Void> sendOtp(@Valid @RequestBody SendRequest body, HttpServletRequest request) {
        if (limiter.allowResetSend(request, body.email())) resets.requestOtp(body.email());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/otp/verify")
    @Operation(summary = "6자리 코드 확인 후 일회용 비밀번호 변경 토큰 발급")
    public ResponseEntity<VerifyResponse> verifyOtp(@Valid @RequestBody VerifyRequest body, HttpServletRequest request) {
        limiter.checkResetConfirm(request, body.email());
        String token = resets.verifyOtp(body.email(), body.code());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new VerifyResponse(token, PasswordResetService.TOKEN_SECONDS));
    }

    @PostMapping("/otp/complete")
    @Operation(summary = "일회용 토큰으로 비밀번호 변경 및 기존 세션 종료")
    public ResponseEntity<Void> completeOtp(@Valid @RequestBody CompleteRequest body, HttpServletRequest request) {
        limiter.checkResetConfirm(request, body.email());
        resets.completeOtp(body.email(), body.resetToken(), body.newPassword());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
