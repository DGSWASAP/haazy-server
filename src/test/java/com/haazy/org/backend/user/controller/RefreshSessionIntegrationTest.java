package com.haazy.org.backend.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:refresh-integration;MODE=MariaDB;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class RefreshSessionIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;

    @Test
    void replayRevokesTheRotatedSessionButKeepsOtherDevicesSignedIn() throws Exception {
        User user = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .password(encoder.encode("Current1!")).name("Owner").nickname("Owner")
                .grade(UserGrade.BRONZE).build());

        String login = login(user);
        String otherAccess = JsonPath.read(login(user), "$.accessToken");
        String first = JsonPath.read(login, "$.refreshToken");

        String refreshed = mvc.perform(tokenRequest("/refresh", first))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String replacement = JsonPath.read(refreshed, "$.refreshToken");
        String access = JsonPath.read(refreshed, "$.accessToken");
        assertThat(replacement).isNotEqualTo(first);

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(user.getId()));
        mvc.perform(tokenRequest("/refresh", first))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mvc.perform(tokenRequest("/refresh", replacement))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + otherAccess))
                .andExpect(status().isOk());
    }

    @Test
    void logoutImmediatelyInvalidatesAccessAndRefreshTokens() throws Exception {
        User user = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .password(encoder.encode("Current1!")).name("Owner").nickname("Owner")
                .grade(UserGrade.BRONZE).build());
        String login = login(user);
        String access = JsonPath.read(login, "$.accessToken");
        String refresh = JsonPath.read(login, "$.refreshToken");

        mvc.perform(tokenRequest("/logout", refresh)).andExpect(status().isNoContent());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mvc.perform(tokenRequest("/refresh", refresh)).andExpect(status().isUnauthorized());
    }

    private String login(User user) throws Exception {
        return mvc.perform(post("/auth/user/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Current1!"}
                                """.formatted(user.getEmail())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private MockHttpServletRequestBuilder tokenRequest(String path, String token) {
        return post("/auth/user" + path).contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(token));
    }
}
