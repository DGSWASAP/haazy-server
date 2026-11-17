package com.haazy.org.backend.security;

import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ApiDocumentationSecurityTest {

    private static final List<String> DOCUMENTATION_PATHS = List.of(
            "/swagger-ui.html", "/swagger-ui/index.html", "/swagger-ui/swagger-initializer.js",
            "/v3/api-docs", "/v3/api-docs/haazy", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config");

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;

    @Test
    void anonymousRequestsCannotReadDocumentationOrSwaggerAssets() throws Exception {
        for (String path : DOCUMENTATION_PATHS) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void regularUsersCannotReadDocumentationOrSwaggerAssets() throws Exception {
        User user = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@docs.test")
                .password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());
        String authorization = "Bearer " + jwt.createAccessToken(user);
        for (String path : DOCUMENTATION_PATHS) {
            mvc.perform(get(path).header("Authorization", authorization)).andExpect(status().isForbidden());
        }
    }

    @Test
    void administratorsCanReadDocumentationAndSwaggerUi() throws Exception {
        String authorization = adminBearer(users, jwt);
        mvc.perform(get("/v3/api-docs/haazy").header("Authorization", authorization)).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui/index.html").header("Authorization", authorization)).andExpect(status().isOk());
    }

    @Test
    void stompTestPageIsNotOnTheRuntimeClasspath() {
        assertThat(new ClassPathResource("static/stomp-test.html").exists()).isFalse();
    }
}
