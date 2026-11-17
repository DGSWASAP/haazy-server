package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.http.MediaType;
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
    void anyoneCanReadDocumentationAndSwaggerAssetsWithoutLogin() throws Exception {
        for (String path : DOCUMENTATION_PATHS) {
            if (path.equals("/swagger-ui.html")) {
                // springdoc forwards the short address to the Swagger UI page.
                mvc.perform(get(path)).andExpect(status().isFound())
                        .andExpect(header().string("Location", containsString("/swagger-ui/index.html")));
            } else {
                mvc.perform(get(path).accept(MediaType.TEXT_HTML, MediaType.ALL)).andExpect(status().isOk());
            }
        }
        mvc.perform(get("/v3/api-docs/haazy")).andExpect(jsonPath("$.info.title").value("Haazy API"));
    }

    @Test
    void openDocumentationDoesNotOpenTheApisItDescribes() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/reports")).andExpect(status().isUnauthorized());
        User user = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@docs.test")
                .password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());
        mvc.perform(get("/api/admin/reports").header("Authorization", "Bearer " + jwt.createAccessToken(user)))
                .andExpect(status().isForbidden());
    }

    @Test
    void anExpiredOrBrokenTokenDoesNotBlockTheDocumentation() throws Exception {
        mvc.perform(get("/v3/api-docs/haazy").header("Authorization", "Bearer broken")).andExpect(status().isOk());
    }

    @Test
    void stompTestPageIsNotOnTheRuntimeClasspath() {
        assertThat(new ClassPathResource("static/stomp-test.html").exists()).isFalse();
    }
}
