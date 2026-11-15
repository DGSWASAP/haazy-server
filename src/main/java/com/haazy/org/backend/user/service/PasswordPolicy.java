package com.haazy.org.backend.user.service;

import java.nio.charset.StandardCharsets;

final class PasswordPolicy {

    private PasswordPolicy() {
    }

    static boolean exceedsBcryptLimit(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > 72;
    }
}
