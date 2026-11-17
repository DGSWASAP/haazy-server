package com.haazy.org.backend.security;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.swagger.local-access=true")
@AutoConfigureMockMvc
class LocalSwaggerDocumentationTest {

    @Autowired MockMvc mvc;

    @Test
    void localhostBrowserCanLoadSwaggerAndApiSpecification() throws Exception {
        mvc.perform(get("/swagger-ui/index.html").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Swagger UI")));
        mvc.perform(get("/swagger-ui/swagger-initializer.js")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/haazy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Haazy API"));
    }

    @Test
    void localDocumentationAccessKeepsOtherHostsAndRegularApisProtected() throws Exception {
        mvc.perform(get("/v3/api-docs/haazy").with(request -> {
            request.setRemoteAddr("192.0.2.10");
            return request;
        })).andExpect(status().isUnauthorized());
        mvc.perform(get("/v3/api-docs/haazy").with(request -> {
            request.setServerName("example.test");
            return request;
        })).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
    }
}
