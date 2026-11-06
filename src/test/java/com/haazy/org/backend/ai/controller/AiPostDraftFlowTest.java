package com.haazy.org.backend.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.ImagePreprocessor.PreparedImage;
import com.haazy.org.backend.ai.service.PhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftClient;
import com.haazy.org.backend.community.repository.CommunityPostRepository;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import com.sun.net.httpserver.HttpServer;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai-post-flow;MODE=MariaDB;DB_CLOSE_DELAY=-1",
        "app.ai.model=gemma-4-31b-it",
        "app.ai.min-request-interval=0s",
        "jwt.accept-legacy-tokens=false"
})
@AutoConfigureMockMvc
class AiPostDraftFlowTest {

    private static final BlockingQueue<CapturedRequest> REQUESTS = new LinkedBlockingQueue<>();
    private static final HttpServer PROVIDER = startProvider();

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ObjectMapper mapper;
    @Autowired @Qualifier("photoDraftAiClient") PhotoDraftAiClient googleClient;
    // Keep the real Google HTTP flow independent of the developer's selected MODE.
    @MockitoBean(name = "activePhotoDraftAiClient") PhotoDraftClient activeClient;
    @Autowired CommunityPostRepository communityPosts;
    @Autowired LostItemRepository lostItems;
    @Autowired ErrandRepository errands;

    private String authorization;

    @DynamicPropertySource
    static void configureLocalProvider(DynamicPropertyRegistry properties) {
        properties.add("app.ai.base-url", () -> "http://127.0.0.1:"
                + PROVIDER.getAddress().getPort() + "/v1beta");
        properties.add("app.ai.api-key", () -> "test-only-key");
    }

    @BeforeEach
    void seed() throws Exception {
        REQUESTS.clear();
        when(activeClient.isConfigured()).thenAnswer(invocation -> googleClient.isConfigured());
        when(activeClient.generate(any(PreparedImage.class), any(PostType.class), anyString()))
                .thenAnswer(invocation -> googleClient.generate(
                        invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
        var owner = users.saveAndFlush(User.builder()
                .email(UUID.randomUUID() + "@dgsw.hs.kr")
                .password(passwordEncoder.encode("DraftTest1!"))
                .name("사진 작성자")
                .nickname("사진 작성자")
                .grade(UserGrade.BRONZE)
                .build());
        String login = mvc.perform(post("/auth/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"DraftTest1!"}
                                """.formatted(owner.getEmail())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        authorization = "Bearer " + mapper.readTree(login).get("accessToken").asText();
    }

    @AfterAll
    static void stopProvider() {
        PROVIDER.stop(0);
    }

    @Test
    void authenticatedPhotoProducesDraftThroughRealServicesWithoutPublishing() throws Exception {
        long communityCount = communityPosts.count();
        long lostCount = lostItems.count();
        long errandCount = errands.count();
        var photo = new MockMultipartFile("image", "camera.png", MediaType.IMAGE_PNG_VALUE,
                generatedPng());

        mvc.perform(multipart("/api/ai/post-drafts").file(photo)
                        .param("postType", "FOUND")
                        .param("context", "학생회실 앞에서 주웠어요.")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.title").value("사진 게시글 초안"))
                .andExpect(jsonPath("$.content").value("사진에 보이는 물건입니다. 확인 후 등록해주세요."));

        CapturedRequest forwarded = REQUESTS.poll(2, TimeUnit.SECONDS);
        assertThat(forwarded).isNotNull();
        assertThat(forwarded.method()).isEqualTo("POST");
        assertThat(forwarded.path()).isEqualTo("/v1beta/models/gemma-4-31b-it:generateContent");
        assertThat(forwarded.apiKey()).isEqualTo("test-only-key");
        assertThat(forwarded.authorization()).isNull();
        assertThat(forwarded.contentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        var body = mapper.readTree(forwarded.body());
        assertThat(body.path("systemInstruction").path("parts").path(0).path("text").asText())
                .isNotBlank();
        assertThat(body.path("contents").path(0).path("role").asText()).isEqualTo("user");
        assertThat(body.path("generationConfig").path("maxOutputTokens").asInt()).isEqualTo(4096);
        var userParts = body.path("contents").path(0).path("parts");
        assertThat(userParts.path(0).path("text").asText())
                .contains("주운 물건", "학생회실 앞에서 주웠어요.");
        var inlineImage = userParts.path(1).path("inlineData");
        assertThat(inlineImage.path("mimeType").asText()).isEqualTo("image/jpeg");
        byte[] sanitized = Base64.getDecoder().decode(inlineImage.path("data").asText());
        assertThat(sanitized[0] & 0xff).isEqualTo(0xff);
        assertThat(sanitized[1] & 0xff).isEqualTo(0xd8);
        var resized = ImageIO.read(new ByteArrayInputStream(sanitized));
        assertThat(resized).isNotNull();
        assertThat(resized.getWidth()).isEqualTo(1024);
        assertThat(resized.getHeight()).isEqualTo(576);
        resized.flush();
        assertThat(REQUESTS).isEmpty();
        assertThat(communityPosts.count()).isEqualTo(communityCount);
        assertThat(lostItems.count()).isEqualTo(lostCount);
        assertThat(errands.count()).isEqualTo(errandCount);
    }

    @Test
    void corruptedImageIsRejectedBeforeLocalProviderReceivesAnything() throws Exception {
        var corrupted = new MockMultipartFile("image", "camera.png", MediaType.IMAGE_PNG_VALUE,
                "not a real image".getBytes(StandardCharsets.UTF_8));

        mvc.perform(multipart("/api/ai/post-drafts").file(corrupted)
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AI_INVALID_IMAGE"));

        assertThat(REQUESTS).isEmpty();
    }

    private static byte[] generatedPng() throws IOException {
        var image = new BufferedImage(1600, 900, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.BLUE);
            graphics.fillRect(100, 100, 500, 300);
        } finally {
            graphics.dispose();
        }
        try (var output = new ByteArrayOutputStream()) {
            assertThat(ImageIO.write(image, "PNG", output)).isTrue();
            return output.toByteArray();
        } finally {
            image.flush();
        }
    }

    private static HttpServer startProvider() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1beta/models/gemma-4-31b-it:generateContent", exchange -> {
                try {
                    REQUESTS.add(new CapturedRequest(exchange.getRequestMethod(),
                            exchange.getRequestURI().getPath(),
                            exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION),
                            exchange.getRequestHeaders().getFirst("x-goog-api-key"),
                            exchange.getRequestHeaders().getFirst(HttpHeaders.CONTENT_TYPE),
                            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                    byte[] response = """
                            {"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"{\\"title\\":\\"사진 게시글 초안\\",\\"content\\":\\"사진에 보이는 물건입니다. 확인 후 등록해주세요.\\"}"}]}}]}
                            """.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "application/json; charset=utf-8");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                } finally {
                    exchange.close();
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private record CapturedRequest(String method, String path, String authorization, String apiKey,
                                   String contentType, String body) {}
}
