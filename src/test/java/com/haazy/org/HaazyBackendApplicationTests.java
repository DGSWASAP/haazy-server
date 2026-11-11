package com.haazy.org;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static com.haazy.org.backend.support.ApiDocumentationAuth.adminBearer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.security.JwtProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
class HaazyBackendApplicationTests {
    @Autowired private JwtProvider jwt;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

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
    @Transactional
    void emailVerificationSendReturnsConflictForAnExistingAccount() throws Exception {
        users.saveAndFlush(User.builder().email("registered@dgsw.hs.kr").password("unused")
                .name("이름").nickname("별명").grade(UserGrade.BRONZE).build());

        mockMvc.perform(post("/auth/user/email-verification/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"Registered@dgsw.hs.kr\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_EMAIL"));
    }

    @Test
    void signupReturnsBadRequestForAPasswordOver72Utf8Bytes() throws Exception {
        mockMvc.perform(post("/auth/user/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"member@dgsw.hs.kr","emailVerificationToken":"signup-token",
                                 "password":"%s","name":"이름","nickname":"별명"}
                                """.formatted("Password1!" + "한".repeat(21))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void groupedOpenApiDocumentIsAvailableToAdmin() throws Exception {
        mockMvc.perform(get("/v3/api-docs/haazy").header("Authorization", adminBearer(users, jwt)))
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
