package com.haazy.org.backend.security;

public record JwtPrincipal(Long id, String email, String grade, Long sessionId) {

    public JwtPrincipal(Long id, String email, String grade) {
        this(id, email, grade, null);
    }
}
