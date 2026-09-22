package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.user.dto.UserDto.LoginRequest;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmRequest;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmResponse;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationSendRequest;
import com.haazy.org.backend.user.dto.UserDto.GoogleLoginRequest;
import com.haazy.org.backend.user.dto.UserDto.NaverLoginRequest;
import com.haazy.org.backend.security.NaverOAuthClient;
import com.haazy.org.backend.user.dto.UserDto.RegistrationStatusResponse;
import com.haazy.org.backend.user.dto.UserDto.SignupRequest;
import com.haazy.org.backend.user.dto.UserDto.SignupResponse;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth/user")
@RequiredArgsConstructor
@Validated
public class UserController {

    private final UserService userService;
    private final NaverOAuthClient naverOAuthClient;

    @PostMapping("/email-verification/send")
    public ResponseEntity<Void> sendEmailVerification(
            @Valid @RequestBody EmailVerificationSendRequest request
    ) {
        userService.sendEmailVerification(request);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/email-verification/confirm")
    public ResponseEntity<EmailVerificationConfirmResponse> confirmEmailVerification(
            @Valid @RequestBody EmailVerificationConfirmRequest request
    ) {
        return ResponseEntity.ok(userService.confirmEmailVerification(request));
    }

    @PostMapping("/signup")
    public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.signup(request));
    }

    @GetMapping("/check-email")
    public ResponseEntity<RegistrationStatusResponse> getRegistrationStatus(
            @RequestParam @NotBlank @Email @Size(max = 254) String email
    ) {
        return ResponseEntity.ok(userService.getRegistrationStatus(email));
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(userService.login(request));
    }

    @PostMapping("/google-login")
    public ResponseEntity<TokenResponse> googleLogin(@Valid @RequestBody GoogleLoginRequest request) {
        return ResponseEntity.ok(userService.googleLogin(request));
    }

    @PostMapping("/naver-login")
    public ResponseEntity<TokenResponse> naverLogin(@Valid @RequestBody NaverLoginRequest request) {
        return ResponseEntity.ok(userService.naverLogin(
                naverOAuthClient.verifyAccessToken(request.naverAccessToken())));
    }
}
