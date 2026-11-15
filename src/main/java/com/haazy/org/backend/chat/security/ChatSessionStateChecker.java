package com.haazy.org.backend.chat.security;

import java.util.Collection;
import java.util.Set;

/**
 * 열려 있는 소켓의 인증 상태가 아직 유효한지 공용 저장소(DB) 기준으로 확인한다.
 * 서버 인스턴스가 여러 대여도, 다른 인스턴스에서 일어난 로그아웃/비밀번호 변경/사용자 삭제를
 * 주기적으로 반영하기 위해 사용한다.
 */
public interface ChatSessionStateChecker {

    /** @return 더 이상 유효하지 않아 연결을 끊어야 하는 사용자 집합 (입력의 부분집합) */
    Set<StompUser> findRevoked(Collection<StompUser> users);
}
