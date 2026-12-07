package com.haazy.org.backend.ai.config;

import com.haazy.org.backend.ai.service.OpenAiPhotoDraftClient;
import com.haazy.org.backend.ai.service.OpenRouterPhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftClient;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class AiConfiguration {
    @Bean("activePhotoDraftAiClient")
    public PhotoDraftClient activePhotoDraftAiClient(
            @Value("${app.ai.provider:openrouter}") String provider,
            PhotoDraftAiClient google, OpenRouterPhotoDraftAiClient openRouter,
            OpenAiPhotoDraftClient openAi) {
        return selectClient(provider, google, openRouter, openAi);
    }

    static PhotoDraftClient selectClient(String provider, PhotoDraftClient google,
            PhotoDraftClient openRouter, PhotoDraftClient openAi) {
        return switch (provider.strip()) {
            case "google" -> google;
            case "openrouter" -> openRouter;
            case "openai" -> openAi;
            default -> throw new IllegalStateException(
                    "AI photo draft provider must be google, openrouter or openai.");
        };
    }

    @Bean("openAiPhotoDraftRestClient")
    public RestClient openAiPhotoDraftRestClient() {
        var http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(45));
        return RestClient.builder().requestFactory(factory).build();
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
