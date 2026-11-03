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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth/user")
@RequiredArgsConstructor
@Tag(name = "사용자 인증", description = "이메일 인증, 회원가입, 가입 여부 확인 및 로그인 API. 모두 인증 없이 호출할 수 있습니다.")
@SecurityRequirements
public class UserController {

    private final UserService userService;
    private final NaverOAuthClient naverOAuthClient;

    @PostMapping("/email-verification/send")
    @Operation(summary = "회원가입 인증번호 발송", description = "**필수 값:** 요청 본문의 `email`.\n\n미가입 이메일로 숫자 6자리 인증번호를 보냅니다. 인증번호는 1분간 유효하며 같은 이메일로 재발송하려면 60초가 지나야 합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "발송 요청 처리 완료. 응답 본문은 없습니다."),
            @ApiResponse(responseCode = "400", description = "이메일 형식 등 요청 값 오류"),
            @ApiResponse(responseCode = "409", description = "이미 가입된 이메일"),
            @ApiResponse(responseCode = "429", description = "60초 이내 재발송 요청"),
            @ApiResponse(responseCode = "503", description = "메일 발송 서비스를 사용할 수 없음")
    })
    public ResponseEntity<Void> sendEmailVerification(
            @Valid @RequestBody EmailVerificationSendRequest request
    ) {
        userService.sendEmailVerification(request);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/email-verification/confirm")
    @Operation(summary = "회원가입 인증번호 확인", description = "**필수 값:** 요청 본문의 `email`, `code`.\n\n이메일로 받은 인증번호를 확인하고 회원가입에 사용할 일회용 토큰을 발급합니다. 인증번호는 최대 5번 시도할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "인증 성공. 15분 유효한 회원가입 토큰 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류, 인증번호 없음·오류·만료")
    })
    public ResponseEntity<EmailVerificationConfirmResponse> confirmEmailVerification(
            @Valid @RequestBody EmailVerificationConfirmRequest request
    ) {
        return ResponseEntity.ok(userService.confirmEmailVerification(request));
    }

    @PostMapping("/signup")
    @Operation(summary = "이메일 회원가입", description = "**필수 값:** 요청 본문의 `email`, `emailVerificationToken`, `password`, `name`, `nickname`.\n\n인증한 이메일과 일회용 가입 토큰으로 계정을 만듭니다. 신규 계정의 기본 등급은 BRONZE입니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "가입 완료. 생성된 사용자 정보 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류 또는 이메일 인증이 완료되지 않음"),
            @ApiResponse(responseCode = "409", description = "이미 가입된 이메일")
    })
    public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.signup(request));
    }

    @GetMapping("/check-email")
    @Operation(summary = "이메일 가입 여부 확인", description = "**필수 값:** 쿼리 매개변수 `email`.\n\n이메일이 이미 등록돼 있는지 확인합니다. 이메일은 대소문자 구분 없이 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "가입 여부 반환"),
            @ApiResponse(responseCode = "400", description = "이메일 누락 또는 형식 오류")
    })
    public ResponseEntity<RegistrationStatusResponse> getRegistrationStatus(
            @Parameter(name = "email", in = ParameterIn.QUERY, required = true,
                    description = "가입 여부를 확인할 이메일. 최대 254자입니다.", example = "user@example.com")
            @RequestParam @NotBlank @Email @Size(max = 254) String email
    ) {
        return ResponseEntity.ok(userService.getRegistrationStatus(email));
    }

    @PostMapping("/login")
    @Operation(summary = "이메일과 비밀번호로 로그인", description = "**필수 값:** 요청 본문의 `email`, `password`.\n\n등록된 이메일과 비밀번호를 확인하고 JWT 액세스 토큰을 발급합니다. 이후 인증이 필요한 API에는 Authorization: Bearer {accessToken} 헤더를 보냅니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공. 액세스 토큰 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류"),
            @ApiResponse(responseCode = "401", description = "이메일 또는 비밀번호 불일치")
    })
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(userService.login(request));
    }

    @PostMapping("/google-login")
    @Operation(summary = "Google 계정으로 로그인", description = "**필수 값:** 요청 본문의 `googleIdToken`.\n\nGoogle ID 토큰을 검증합니다. 같은 이메일로 가입한 계정이 있으면 Google 계정을 연결하고 JWT 액세스 토큰을 발급합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공. 액세스 토큰 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류"),
            @ApiResponse(responseCode = "401", description = "Google 토큰이 유효하지 않음"),
            @ApiResponse(responseCode = "404", description = "같은 이메일로 가입한 계정이 없음"),
            @ApiResponse(responseCode = "409", description = "다른 Google 계정에 연결된 이메일"),
            @ApiResponse(responseCode = "503", description = "Google 인증 서비스를 사용할 수 없음")
    })
    public ResponseEntity<TokenResponse> googleLogin(@Valid @RequestBody GoogleLoginRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(userService.googleLogin(request));
    }

    @PostMapping("/naver-login")
    @Operation(summary = "네이버 SDK 토큰으로 로그인", description = "**필수 값:** 요청 본문의 `naverAccessToken`.\n\n네이버 Android/iOS SDK에서 받은 액세스 토큰을 검증합니다. 같은 이메일로 가입한 계정이 있으면 네이버 계정을 연결하고 JWT 액세스 토큰을 발급합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공. 액세스 토큰 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류"),
            @ApiResponse(responseCode = "401", description = "네이버 토큰이 유효하지 않음"),
            @ApiResponse(responseCode = "404", description = "같은 이메일로 가입한 계정이 없음"),
            @ApiResponse(responseCode = "409", description = "다른 네이버 계정에 연결된 이메일"),
            @ApiResponse(responseCode = "503", description = "네이버 인증 서비스를 사용할 수 없음")
    })
    public ResponseEntity<TokenResponse> naverLogin(@Valid @RequestBody NaverLoginRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(userService.naverLogin(
                naverOAuthClient.verifyAccessToken(request.naverAccessToken())));
    }
}
