package com.haazy.org;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class HaazyBackendApplicationTests {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void contextLoads() {
    }

    @Test
    void signupAndLoginAreAvailableWithoutAuthentication() throws Exception {
        mockMvc.perform(post("/auth/user/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/auth/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void groupedOpenApiDocumentIsAvailableWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/v3/api-docs/haazy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Haazy API"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme")
                        .value("bearer"))
                .andExpect(jsonPath("$.components.schemas.SignupRequest.properties.email.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.GoogleLoginRequest.properties.googleIdToken.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.LoginRequest.properties.email.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.SignupRequest.properties.password.example")
                        .value("Password1!"))
                .andExpect(jsonPath("$.components.schemas.LoginRequest.properties.password.example")
                        .value("Password1!"));
    }
}
