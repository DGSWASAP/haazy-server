package com.haazy.org.backend.chat.security;

import java.security.Principal;

/** STOMP 세션의 인증 주체. getName()이 JWT의 email을 반환한다. */
public record StompUser(Long id, String email) implements Principal {

    @Override
    public String getName() {
        return email;
    }
}
