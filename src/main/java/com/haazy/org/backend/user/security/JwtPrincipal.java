package com.haazy.org.backend.user.security;

public record JwtPrincipal(Long id, String loginId, String grade) {
}
