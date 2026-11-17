package com.haazy.org.backend.user.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class AccountPageFormTest {

    @Test
    void passwordFormsUsePostSoAFailedScriptNeverPutsThePasswordInTheUrl() throws Exception {
        String page = new ClassPathResource("static/account/index.html").getContentAsString(StandardCharsets.UTF_8);

        assertThat(page).contains("<form id=\"signup-form\" method=\"post\">");
        assertThat(page).contains("<form id=\"login-form\" method=\"post\">");
    }
}
