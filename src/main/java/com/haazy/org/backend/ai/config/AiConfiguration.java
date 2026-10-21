package com.haazy.org.backend.ai.config;

import com.haazy.org.backend.ai.service.OpenRouterPhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class AiConfiguration {
    // 0: Google Gemini API, 1: OpenRouter API. 변경 후 서버를 다시 실행하세요.
    public static final int MODE = 1;

    @Bean("activePhotoDraftAiClient")
    public PhotoDraftClient activePhotoDraftAiClient(@Qualifier("photoDraftAiClient") PhotoDraftAiClient google,
            @Qualifier("openRouterPhotoDraftAiClient") OpenRouterPhotoDraftAiClient openRouter) {
        return selectClient(MODE, google, openRouter);
    }

    static PhotoDraftClient selectClient(int mode, PhotoDraftClient google, PhotoDraftClient openRouter) {
        return switch (mode) {
            case 0 -> google;
            case 1 -> openRouter;
            default -> throw new IllegalStateException("AI MODE는 0(Google) 또는 1(OpenRouter)이어야 합니다.");
        };
    }

    @Bean("photoDraftRestClient")
    public RestClient photoDraftRestClient(
            @Value("${app.ai.base-url:https://generativelanguage.googleapis.com/v1beta}") String baseUrl) {
        return restClient(baseUrl);
    }

    @Bean("openRouterPhotoDraftRestClient")
    public RestClient openRouterPhotoDraftRestClient(
            @Value("${app.ai.openrouter.base-url:https://openrouter.ai/api/v1}") String baseUrl) {
        return restClient(baseUrl);
    }

    private RestClient restClient(String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(45));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
