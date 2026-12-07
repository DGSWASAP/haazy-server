package com.haazy.org.backend.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:openai-photo-flow;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "app.ai.provider=openai",
        "app.ai.openai.api-key=synthetic-openai-key",
        "app.ai.min-request-interval=0s"
})
@AutoConfigureMockMvc
class OpenAiPhotoDraftFlowTest {
    private static final String ENDPOINT = "https://api.openai.com/v1/responses";
    private static MockRestServiceServer provider;

    @TestBean(methodName = "mockProvider")
    RestClient openAiPhotoDraftRestClient;

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ObjectMapper mapper;
    private String bearer;

    static RestClient mockProvider() {
        var builder = RestClient.builder();
        provider = MockRestServiceServer.bindTo(builder).build();
        return builder.build();
    }

    @BeforeEach
    void login() throws Exception {
        provider.reset();
        var user = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@dgsw.hs.kr")
                .password(passwordEncoder.encode("DraftTest1!")).name("테스트").nickname("테스트")
                .grade(UserGrade.BRONZE).build());
        var result = mvc.perform(post("/auth/user/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"DraftTest1!"}
                                """.formatted(user.getEmail())))
                .andExpect(status().isOk()).andReturn();
        bearer = "Bearer " + mapper.readTree(result.getResponse().getContentAsString()).path("accessToken").asText();
    }

    @Test
    void existingMultipartEntryPointUsesLunaWithSanitizedJpegAndReturnsOnlyDraft() throws Exception {
        provider.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer synthetic-openai-key"))
                .andExpect(jsonPath("$.model").value("gpt-6-luna"))
                .andExpect(jsonPath("$.store").value(false))
                .andExpect(jsonPath("$.reasoning.effort").value("none"))
                .andExpect(jsonPath("$.max_output_tokens").value(1200))
                .andExpect(jsonPath("$.text.format.strict").value(true))
                .andExpect(jsonPath("$.input[0].content[1].detail").value("low"))
                .andExpect(request -> {
                    var json = mapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
                    var content = json.path("input").path(0).path("content");
                    assertThat(content.path(0).path("text").asText()).contains("주운 물건", "교실 앞");
                    var data = content.path(1).path("image_url").asText();
                    assertThat(data).startsWith("data:image/jpeg;base64,");
                    var jpeg = Base64.getDecoder().decode(data.substring(data.indexOf(',') + 1));
                    assertThat(jpeg).startsWith((byte) 0xff, (byte) 0xd8);
                    assertThat(ImageIO.read(new ByteArrayInputStream(jpeg)).getWidth()).isEqualTo(1024);
                })
                .andRespond(withSuccess("""
                        {"status":"completed","output":[{"type":"reasoning"},{"type":"message","content":[
                          {"type":"output_text","text":"{\\"title\\":\\"물건 주인을 찾습니다\\",\\"content\\":\\"교실 앞에서 물건을 주웠습니다.\\"}"}]}]}
                        """, MediaType.APPLICATION_JSON));

        mvc.perform(multipart("/api/ai/post-drafts").file(photo()).param("postType", "FOUND")
                        .param("context", "교실 앞").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Cache-Control", "no-store"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.title")
                        .value("물건 주인을 찾습니다"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content")
                        .value("교실 앞에서 물건을 주웠습니다."));
        provider.verify();
    }

    @ParameterizedTest
    @CsvSource({"429,429,AI_PROVIDER_RATE_LIMITED", "401,503,AI_UNAVAILABLE", "504,504,AI_TIMEOUT",
            "302,502,AI_PROVIDER_ERROR"})
    void preservesExistingHttpErrorContract(int upstream, int expected, String code) throws Exception {
        provider.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.valueOf(upstream))
                .header("Location", "https://example.invalid/other"));
        mvc.perform(multipart("/api/ai/post-drafts").file(photo()).header("Authorization", bearer))
                .andExpect(status().is(expected))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value(code));
        provider.verify();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"status\":\"incomplete\",\"incomplete_details\":{\"reason\":\"max_output_tokens\"}}|502|AI_RESPONSE_INCOMPLETE",
            "{\"status\":\"incomplete\",\"incomplete_details\":{\"reason\":\"content_filter\"}}|422|AI_CONTENT_REJECTED",
            "{\"status\":\"completed\",\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"refusal\"}]}]}|422|AI_CONTENT_REJECTED",
            "{\"status\":\"completed\",\"output\":[]}|502|AI_INVALID_RESPONSE"
    })
    void mapsProviderResponseStates(String upstream, int expected, String code) throws Exception {
        provider.expect(requestTo(ENDPOINT)).andRespond(withSuccess(upstream, MediaType.APPLICATION_JSON));
        mvc.perform(multipart("/api/ai/post-drafts").file(photo()).header("Authorization", bearer))
                .andExpect(status().is(expected))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value(code));
        provider.verify();
    }

    @Test
    void anonymousAndInvalidImageRequestsDoNotReachProvider() throws Exception {
        mvc.perform(multipart("/api/ai/post-drafts").file(photo())).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/ai/post-drafts")
                        .file(new MockMultipartFile("image", "broken.png", "image/png", new byte[] {1, 2}))
                        .header("Authorization", bearer))
                .andExpect(status().isBadRequest());
        provider.verify();
    }

    private MockMultipartFile photo() throws Exception {
        var image = new BufferedImage(1200, 700, BufferedImage.TYPE_INT_RGB);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "PNG", output);
        return new MockMultipartFile("image", "synthetic.png", "image/png", output.toByteArray());
    }
}
