package com.haazy.org.backend.support;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.util.UUID;

public final class ApiDocumentationAuth {

    private ApiDocumentationAuth() {
    }

    public static String adminBearer(UserRepository users, JwtProvider jwt) {
        User admin = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@docs.test")
                .password("unused").name("Docs admin").nickname("Docs admin").grade(UserGrade.ADMIN).build());
        return "Bearer " + jwt.createAccessToken(admin);
    }
}
