package com.haazy.org.backend.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    DUPLICATE_EMAIL(HttpStatus.CONFLICT, "DUPLICATE_EMAIL", "이미 가입된 이메일 또는 간편 로그인 계정입니다."),
    INVALID_GOOGLE_TOKEN(HttpStatus.UNAUTHORIZED, "INVALID_GOOGLE_TOKEN", "구글 인증이 유효하지 않습니다. 다시 인증해 주세요."),
    GOOGLE_AUTH_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "GOOGLE_AUTH_UNAVAILABLE", "현재 구글 인증을 사용할 수 없습니다."),
    GOOGLE_ACCOUNT_NOT_REGISTERED(HttpStatus.NOT_FOUND, "GOOGLE_ACCOUNT_NOT_REGISTERED", "가입된 이메일이 아닙니다. 먼저 회원가입을 해주세요."),
    GOOGLE_ACCOUNT_CONFLICT(HttpStatus.CONFLICT, "GOOGLE_ACCOUNT_CONFLICT", "다른 구글 계정에 이미 연결된 이메일입니다."),
    EMAIL_AUTH_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "EMAIL_AUTH_UNAVAILABLE", "현재 인증 메일을 보낼 수 없습니다."),
    EMAIL_VERIFICATION_NOT_FOUND(HttpStatus.BAD_REQUEST, "EMAIL_VERIFICATION_NOT_FOUND", "인증번호를 먼저 요청해주세요."),
    INVALID_EMAIL_VERIFICATION_CODE(HttpStatus.BAD_REQUEST, "INVALID_EMAIL_VERIFICATION_CODE", "인증번호가 올바르지 않습니다."),
    EMAIL_VERIFICATION_EXPIRED(HttpStatus.BAD_REQUEST, "EMAIL_VERIFICATION_EXPIRED", "인증번호가 만료되었습니다. 다시 요청해주세요."),
    EMAIL_VERIFICATION_REQUIRED(HttpStatus.BAD_REQUEST, "EMAIL_VERIFICATION_REQUIRED", "이메일 인증을 완료해주세요."),
    AUTH_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "AUTH_RATE_LIMITED", "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    SECURITY_STATE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "SECURITY_STATE_UNAVAILABLE", "현재 인증 상태를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    EMAIL_VERIFICATION_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "EMAIL_VERIFICATION_RATE_LIMITED", "인증번호는 1분 후 다시 요청할 수 있습니다."),

    AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "AI 글쓰기를 사용할 수 없습니다. 서버의 API 설정을 확인하거나 잠시 후 다시 시도해주세요."),
    AI_INVALID_IMAGE(HttpStatus.BAD_REQUEST, "AI_INVALID_IMAGE", "정상적인 JPEG 또는 PNG 사진을 선택해주세요. 최대 2000만 화소까지 지원합니다."),
    AI_IMAGE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "AI_IMAGE_TOO_LARGE", "사진 용량은 5MiB 이하여야 합니다."),
    AI_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "AI_RATE_LIMITED", "AI 요청이 많습니다. 10초 이상 기다린 뒤 다시 시도해주세요."),
    AI_PROVIDER_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "AI_PROVIDER_RATE_LIMITED", "선택한 AI 서비스의 호출 한도를 초과했습니다. 잠시 후 다시 시도하거나 해당 서비스에서 사용량과 한도를 확인해주세요."),
    AI_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "AI_TIMEOUT", "AI 응답 시간이 초과되었습니다. 잠시 후 다시 시도해주세요."),
    AI_PROVIDER_ERROR(HttpStatus.BAD_GATEWAY, "AI_PROVIDER_ERROR", "AI 서비스에서 오류가 발생했습니다. 잠시 후 다시 시도해주세요."),
    AI_INVALID_RESPONSE(HttpStatus.BAD_GATEWAY, "AI_INVALID_RESPONSE", "AI가 올바른 초안을 만들지 못했습니다. 다시 시도해주세요."),
    AI_RESPONSE_INCOMPLETE(HttpStatus.BAD_GATEWAY, "AI_RESPONSE_INCOMPLETE", "AI 응답이 중간에 끊겼습니다. 추가 메모를 짧게 줄이거나 잠시 후 다시 시도해주세요."),
    AI_CONTENT_REJECTED(HttpStatus.UNPROCESSABLE_ENTITY, "AI_CONTENT_REJECTED", "AI 서비스가 이 사진을 처리하지 못했습니다. 다른 사진을 선택해주세요."),

    CHAT_ROOM_NOT_FOUND(HttpStatus.NOT_FOUND, "CHAT_ROOM_NOT_FOUND", "채팅방을 찾을 수 없습니다."),
    CHAT_ROOM_NAME_REQUIRED(HttpStatus.BAD_REQUEST, "CHAT_ROOM_NAME_REQUIRED", "채팅방 이름은 필수입니다."),
    CHAT_MESSAGE_CONTENT_REQUIRED(HttpStatus.BAD_REQUEST, "CHAT_MESSAGE_CONTENT_REQUIRED", "메시지 내용은 필수입니다."),
    CHAT_REQUEST_CONFLICT(HttpStatus.CONFLICT,"CHAT_REQUEST_CONFLICT","같은 요청 ID의 메시지 내용을 변경하거나 삭제된 사진을 다시 전송할 수 없습니다."),
    CHAT_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS,"CHAT_RATE_LIMITED","메시지를 너무 빠르게 보내고 있습니다. 잠시 후 다시 시도해주세요."),
    CHAT_MESSAGE_NOT_FOUND(HttpStatus.NOT_FOUND,"CHAT_MESSAGE_NOT_FOUND","해당 대화의 메시지를 찾을 수 없습니다."),
    CHAT_PHOTO_NOT_FOUND(HttpStatus.NOT_FOUND,"CHAT_PHOTO_NOT_FOUND","사진이 없거나 삭제됐습니다."),
    CHAT_INQUIRY_NOT_AVAILABLE(HttpStatus.CONFLICT,"CHAT_INQUIRY_NOT_AVAILABLE","현재 게시글에는 새 문의방을 만들 수 없습니다."),

    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "사용자를 찾을 수 없습니다."),
    SELF_DELETION_NOT_ALLOWED(HttpStatus.CONFLICT, "SELF_DELETION_NOT_ALLOWED", "관리자는 본인 계정을 삭제할 수 없습니다."),
    INVALID_CURRENT_PASSWORD(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "현재 비밀번호가 일치하지 않습니다."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "세션이 만료되었습니다. 다시 로그인해 주세요."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "이메일 또는 비밀번호가 일치하지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "인증이 필요한 요청입니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "FORBIDDEN", "접근 권한이 없습니다."),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "요청 값이 올바르지 않습니다."),
    PUSH_LOGIN_REQUIRED(HttpStatus.UNAUTHORIZED, "PUSH_LOGIN_REQUIRED", "기기 등록을 위해 다시 로그인해주세요."),
    PUSH_DEVICE_NOT_FOUND(HttpStatus.NOT_FOUND, "PUSH_DEVICE_NOT_FOUND", "등록된 본인 기기를 찾을 수 없습니다."),
    PUSH_DEVICE_CONFLICT(HttpStatus.CONFLICT, "PUSH_DEVICE_CONFLICT", "기기 등록 상태가 변경되었습니다. 기존 계정에서 로그아웃한 뒤 다시 시도해주세요."),
    PUSH_DEVICE_LIMIT(HttpStatus.CONFLICT, "PUSH_DEVICE_LIMIT", "계정당 푸시 기기는 최대 10대입니다. 이전 기기를 해제해주세요."),
    ERRAND_NOT_FOUND(HttpStatus.NOT_FOUND, "ERRAND_NOT_FOUND", "심부름을 찾을 수 없습니다."),
    CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "카테고리를 찾을 수 없습니다."),
    ERRAND_ACCESS_DENIED(HttpStatus.FORBIDDEN, "ERRAND_ACCESS_DENIED", "해당 심부름에 접근할 권한이 없습니다."),
    ERRAND_NOT_EDITABLE(HttpStatus.BAD_REQUEST, "ERRAND_NOT_EDITABLE", "현재 상태에서는 심부름을 수정할 수 없습니다."),
    ERRAND_PHOTO_NOT_FOUND(HttpStatus.NOT_FOUND, "ERRAND_PHOTO_NOT_FOUND", "심부름 사진을 찾을 수 없습니다."),
    ERRAND_PHOTO_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "ERRAND_PHOTO_LIMIT_EXCEEDED", "심부름 사진은 게시글당 최대 5장까지 첨부할 수 있습니다."),
    ERRAND_PHOTO_REQUEST_CONFLICT(HttpStatus.CONFLICT, "ERRAND_PHOTO_REQUEST_CONFLICT", "같은 업로드 요청 ID로 사진을 변경하거나 삭제된 사진을 다시 올릴 수 없습니다."),
    LOST_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "LOST_ITEM_NOT_FOUND", "분실물 게시글을 찾을 수 없습니다."),
    LOST_ITEM_ACCESS_DENIED(HttpStatus.FORBIDDEN, "LOST_ITEM_ACCESS_DENIED", "분실물 게시글 작성자만 수정하거나 삭제할 수 있습니다."),
    LOST_ITEM_STATE_CONFLICT(HttpStatus.CONFLICT, "LOST_ITEM_STATE_CONFLICT", "현재 분실물 게시글 상태에서는 요청을 처리할 수 없습니다."),
    LOST_PHOTO_NOT_FOUND(HttpStatus.NOT_FOUND, "LOST_PHOTO_NOT_FOUND", "분실물 사진을 찾을 수 없습니다."),
    LOST_PHOTO_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "LOST_PHOTO_LIMIT_EXCEEDED", "분실물 사진은 게시글당 최대 5장까지 첨부할 수 있습니다."),
    LOST_PHOTO_REQUEST_CONFLICT(HttpStatus.CONFLICT, "LOST_PHOTO_REQUEST_CONFLICT", "같은 업로드 요청 ID로 사진을 변경하거나 삭제된 사진을 다시 올릴 수 없습니다."),
    INVALID_IMAGE(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "정상적인 JPEG 또는 PNG 사진을 선택해주세요. 최대 2000만 화소까지 지원합니다."),
    IMAGE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "사진 용량은 5MiB 이하여야 합니다."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "지원하지 않는 요청 Content-Type입니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "지원하지 않는 요청 메서드입니다."),
    INSUFFICIENT_POINTS(HttpStatus.CONFLICT, "INSUFFICIENT_POINTS", "사용 가능한 포인트가 부족합니다."),
    ERRAND_STATE_CONFLICT(HttpStatus.CONFLICT, "ERRAND_STATE_CONFLICT", "현재 심부름 단계에서는 처리할 수 없습니다."),
    ERRAND_APPLICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "ERRAND_APPLICATION_NOT_FOUND", "신청 내역을 찾을 수 없습니다."),
    ERRAND_ACTION_NOT_FOUND(HttpStatus.NOT_FOUND, "ERRAND_ACTION_NOT_FOUND", "완료·취소 요청을 찾을 수 없습니다."),
    ERRAND_REVIEW_REQUIRED(HttpStatus.CONFLICT, "ERRAND_REVIEW_REQUIRED", "운영자 검토 단계에서는 당사자가 정산할 수 없습니다. 의견을 제출해주세요."),
    ERRAND_REQUEST_CONFLICT(HttpStatus.CONFLICT, "ERRAND_REQUEST_CONFLICT", "같은 요청 ID로 내용을 변경할 수 없습니다."),
    POINT_HOLD_NOT_FOUND(HttpStatus.NOT_FOUND, "POINT_HOLD_NOT_FOUND", "심부름의 포인트 보관 기록이 없습니다."),
    POINT_HOLD_STATE_CONFLICT(HttpStatus.CONFLICT, "POINT_HOLD_STATE_CONFLICT", "현재 포인트 보관 상태에서는 처리할 수 없습니다."),
    WITHDRAWAL_CONFIRMATION_CHANGED(HttpStatus.CONFLICT, "WITHDRAWAL_CONFIRMATION_CHANGED", "포인트 잔액을 다시 확인해 주세요."),
    USER_HAS_RESERVED_POINTS(HttpStatus.CONFLICT, "USER_HAS_RESERVED_POINTS", "포인트 보관·지급 대기 중인 심부름이 있어 회원을 삭제할 수 없습니다."),
    REPORT_NOT_FOUND(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "신고를 찾을 수 없습니다."),
    REPORT_TARGET_NOT_FOUND(HttpStatus.NOT_FOUND, "REPORT_TARGET_NOT_FOUND", "신고할 대상을 찾을 수 없습니다."),
    REPORT_SELF_TARGET(HttpStatus.BAD_REQUEST, "REPORT_SELF_TARGET", "본인 또는 본인이 작성한 항목은 신고할 수 없습니다."),
    REPORT_REQUEST_CONFLICT(HttpStatus.CONFLICT, "REPORT_REQUEST_CONFLICT", "같은 requestId의 신고 내용이 달라졌습니다."),
    REPORT_ALREADY_PROCESSED(HttpStatus.CONFLICT, "REPORT_ALREADY_PROCESSED", "처리가 끝난 신고입니다."),
    INTERACTION_BLOCKED(HttpStatus.FORBIDDEN, "INTERACTION_BLOCKED", "현재 이 회원과 개인 채팅이나 새 매칭을 진행할 수 없습니다."),
    INQUIRY_NOT_FOUND(HttpStatus.NOT_FOUND, "INQUIRY_NOT_FOUND", "문의를 찾을 수 없습니다."),
    INQUIRY_REQUEST_CONFLICT(HttpStatus.CONFLICT, "INQUIRY_REQUEST_CONFLICT", "같은 requestId로 문의 내용을 변경할 수 없습니다."),
    INQUIRY_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "INQUIRY_RATE_LIMITED", "문의는 10분 동안 최대 5건 접수할 수 있습니다."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "서버 내부 오류가 발생했습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
