package com.haazy.org.backend;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class HaazyBackendApplicationTests {
    @Autowired private JwtProvider jwt;

    @Autowired private UserRepository users;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void contextLoads() {
    }

    @Test
    void groupedOpenApiDocumentIsAvailableToAdmin() throws Exception {
        mockMvc.perform(get("/v3/api-docs/haazy").header("Authorization", adminBearer(users, jwt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Haazy API"));
    }
}
