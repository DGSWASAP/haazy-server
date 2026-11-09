package com.haazy.org.backend.security;

/** 사용자가 삭제(강제 탈퇴)되어 열려 있는 모든 실시간 연결을 끊어야 할 때 발행한다. */
public record UserDeleted(Long userId) {
}
