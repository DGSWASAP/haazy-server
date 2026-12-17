package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.user.dto.UserDto.LoginRequest;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmRequest;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationConfirmResponse;
import com.haazy.org.backend.user.dto.UserDto.EmailVerificationSendRequest;
import com.haazy.org.backend.user.dto.UserDto.GoogleLoginRequest;
import com.haazy.org.backend.security.AuthRequestLimiter;
import com.haazy.org.backend.user.dto.UserDto.SignupRequest;
import com.haazy.org.backend.user.dto.UserDto.SignupResponse;
import com.haazy.org.backend.user.dto.UserDto.TokenResponse;
import com.haazy.org.backend.user.service.EmailNormalizer;
import com.haazy.org.backend.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import com.haazy.org.backend.exception.ErrorResponse;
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
@Tag(name = "사용자 인증", description = "이메일 인증, 회원가입 및 로그인 API. 모두 인증 없이 호출할 수 있습니다.")
@SecurityRequirements
public class UserController {

    private final UserService userService;
    private final AuthRequestLimiter authRequests;

    @PostMapping("/email-verification/send")
    @Operation(summary = "회원가입 인증번호 발송", description = "**필수 값:** 요청 본문의 `email`.\n\n학교 이메일로 숫자 6자리 인증번호를 보냅니다. 인증번호는 1분간 유효합니다. 재발송 대기 중이거나 가입 토큰이 유효하면 추가 메일 없이 202를 반환합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "발송 요청 처리 완료. 응답 본문은 없습니다."),
            @ApiResponse(responseCode = "400", description = "이메일 형식 등 요청 값 오류"),
            @ApiResponse(responseCode = "409", description = "이미 가입된 이메일(DUPLICATE_EMAIL)"),
            @ApiResponse(responseCode = "429", description = "IP별 발송 요청 한도 초과"),
            @ApiResponse(responseCode = "503", description = "메일 발송 서비스를 사용할 수 없음")
    })
    public ResponseEntity<Void> sendEmailVerification(
            @Valid @RequestBody EmailVerificationSendRequest request,
            HttpServletRequest httpRequest
    ) {
        authRequests.checkEmailSend(httpRequest);
        userService.sendEmailVerification(request);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/email-verification/confirm")
    @Operation(summary = "회원가입 인증번호 확인", description = "**필수 값:** 요청 본문의 `email`, `code`.\n\n이메일로 받은 인증번호를 확인하고 회원가입에 사용할 일회용 토큰을 발급합니다. 인증번호는 최대 5번 시도할 수 있습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "인증 성공. 15분 유효한 회원가입 토큰 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류 또는 유효하지 않은 인증번호"),
            @ApiResponse(responseCode = "429", description = "IP별 인증번호 확인 한도 초과")
    })
    public ResponseEntity<EmailVerificationConfirmResponse> confirmEmailVerification(
            @Valid @RequestBody EmailVerificationConfirmRequest request,
            HttpServletRequest httpRequest
    ) {
        authRequests.checkEmailConfirm(httpRequest);
        return ResponseEntity.ok(userService.confirmEmailVerification(request));
    }

    @PostMapping(value = "/signup", produces = "application/json")
    @Operation(summary = "학교 이메일 회원가입·최초 100P 지급", description = "**필수 값:** 요청 본문의 `email`, `emailVerificationToken`, `password`, `name`, `nickname`, `termsVersion`. 가입 전 /api/info/public에서 안내한 약관에 동의한 경우 해당 버전을 전송합니다. 기존 가입 호환 설정을 사용 중인 서버에서만 버전을 생략할 수 있습니다.\n\n인증한 @dgsw.hs.kr 이메일과 일회용 가입 토큰으로 BRONZE 계정을 만듭니다. 최초 가입 100P 원장·이메일별 중복 방지 기록·회원 생성은 함께 성공하거나 롤백합니다. 이메일 대소문자와 앞뒤 공백을 정규화하며 같은 이메일 재가입에는 다시 지급하지 않습니다. 이번 지급액은 signupBonusPoints(100 또는 0), 결과는 signupBonusStatus(PAID/ALREADY_PAID/HISTORY_UNKNOWN)입니다. 기존 이메일의 지급 이력이 미확인이면 가입은 성공하고 지급은 보류합니다. 현재 잔액은 인증 후 내 정보·포인트 요약으로 조회합니다. 같은 가입 요청 재전송은 새 100P를 만들지 않으며 400 또는 409일 수 있습니다. 가입 응답을 받지 못했으면 로그인으로 가입 여부를 확인합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "가입 완료. 생성된 사용자 정보 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류 또는 이메일 인증 토큰 무효·만료·사용됨(VALIDATION_FAILED/EMAIL_VERIFICATION_REQUIRED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "이미 가입된 이메일(DUPLICATE_EMAIL)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "500", description = "회원·포인트 저장 실패. 가입·가입 토큰 사용·지급·중복 방지 기록을 함께 롤백", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(userService.signup(request));
    }

    @PostMapping("/login")
    @Operation(summary = "이메일과 비밀번호로 로그인", description = "**필수 값:** 요청 본문의 `email`, `password`.\n\n등록된 이메일과 비밀번호를 확인하고 JWT 액세스 토큰을 발급합니다. 이후 인증이 필요한 API에는 Authorization: Bearer {accessToken} 헤더를 보냅니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공. 액세스 토큰 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류"),
            @ApiResponse(responseCode = "401", description = "이메일 또는 비밀번호 불일치"),
            @ApiResponse(responseCode = "429", description = "로그인 요청 한도 초과")
    })
    public ResponseEntity<TokenResponse> login(
            @Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest
    ) {
        authRequests.checkPasswordLogin(httpRequest, EmailNormalizer.normalize(request.email()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(userService.login(request));
    }

    @PostMapping("/google-login")
    @Operation(summary = "Google 계정으로 로그인", description = "**필수 값:** 요청 본문의 `googleIdToken`.\n\n학교 Google Workspace 계정의 ID 토큰을 검증합니다. 이미 연결된 계정으로 로그인합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "로그인 성공. 액세스 토큰 반환"),
            @ApiResponse(responseCode = "400", description = "요청 값 오류"),
            @ApiResponse(responseCode = "401", description = "Google 토큰이 유효하지 않음"),
            @ApiResponse(responseCode = "404", description = "이미 연결된 Google 계정이 없음"),
            @ApiResponse(responseCode = "409", description = "다른 Google 계정에 연결된 이메일"),
            @ApiResponse(responseCode = "429", description = "IP별 Google 로그인 요청 한도 초과"),
            @ApiResponse(responseCode = "503", description = "Google 인증 서비스를 사용할 수 없음")
    })
    public ResponseEntity<TokenResponse> googleLogin(
            @Valid @RequestBody GoogleLoginRequest request, HttpServletRequest httpRequest
    ) {
        authRequests.checkGoogleLogin(httpRequest);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(userService.googleLogin(request));
    }
}
