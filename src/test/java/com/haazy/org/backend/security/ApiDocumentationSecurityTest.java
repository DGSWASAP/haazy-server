package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.RefreshSessionService;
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
            "/swagger-ui/swagger-ui-bundle.js", "/swagger-ui/swagger-ui.css",
            "/v3/api-docs", "/v3/api-docs/haazy", "/v3/api-docs.yaml",
            "/v3/api-docs.yaml/haazy", "/v3/api-docs/swagger-config");

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RefreshSessionService sessions;

    private User user(UserGrade grade) {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@docs.test")
                .password("unused").name("Tester").nickname("Tester").grade(grade).build());
    }

    @Test
    void onlyAdminsCanReadDocumentationAndSwaggerAssets() throws Exception {
        String member = "Bearer " + sessions.issue(user(UserGrade.BRONZE)).accessToken();
        String admin = "Bearer " + sessions.issue(user(UserGrade.ADMIN)).accessToken();
        for (String path : DOCUMENTATION_PATHS) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", member)).andExpect(status().isForbidden());
            var result = mvc.perform(get(path).header("Authorization", admin));
            if (path.equals("/swagger-ui.html")) {
                result.andExpect(status().isFound())
                        .andExpect(header().string("Location", containsString("/swagger-ui/index.html")));
            } else {
                result.andExpect(status().isOk());
            }
        }
        mvc.perform(post("/auth/admin/swagger")).andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/admin/swagger").header("Authorization", member)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reports").header("Authorization", member)).andExpect(status().isForbidden());
    }

    @Test
    void browserAccessIsReadOnlyAndTracksCurrentGradeAndSession() throws Exception {
        User admin = user(UserGrade.ADMIN);
        var login = sessions.issue(admin);
        var response = mvc.perform(post("/auth/admin/swagger").header("Authorization", "Bearer " + login.accessToken()))
                .andExpect(status().isNoContent()).andReturn().getResponse();
        assertThat(response.getHeaders("Set-Cookie")).hasSize(4)
                .allSatisfy(value -> assertThat(value).contains("HttpOnly", "Secure", "SameSite=Strict", "Max-Age=600"));
        var cookie = response.getCookie(DocumentationAccess.COOKIE);
        mvc.perform(get("/v3/api-docs/haazy").cookie(cookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Haazy API"));
        mvc.perform(get("/api/users/me").cookie(cookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/reports").cookie(cookie)).andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/admin/swagger").cookie(cookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/v3/api-docs/haazy").cookie(cookie).header("Authorization", "Bearer broken"))
                .andExpect(status().isUnauthorized());

        admin.update(null, null, UserGrade.BRONZE);
        users.saveAndFlush(admin);
        mvc.perform(get("/v3/api-docs/haazy").cookie(cookie)).andExpect(status().isForbidden());
        sessions.revoke(login.refreshToken());
        mvc.perform(get("/v3/api-docs/haazy").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void stompTestPageIsNotOnTheRuntimeClasspath() {
        assertThat(new ClassPathResource("static/stomp-test.html").exists()).isFalse();
    }
}
