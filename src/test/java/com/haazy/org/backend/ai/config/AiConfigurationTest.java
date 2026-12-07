package com.haazy.org.backend.ai.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.haazy.org.backend.ai.service.OpenAiPhotoDraftClient;
import com.haazy.org.backend.ai.service.OpenRouterPhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftClient;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class AiConfigurationTest {
    @Test
    void selectsOnlyTheRequestedProvider() {
        var google = mock(PhotoDraftClient.class);
        var router = mock(PhotoDraftClient.class);
        var openAi = mock(PhotoDraftClient.class);

        assertThat(AiConfiguration.selectClient("google", google, router, openAi)).isSameAs(google);
        assertThat(AiConfiguration.selectClient("openrouter", google, router, openAi)).isSameAs(router);
        assertThat(AiConfiguration.selectClient("openai", google, router, openAi)).isSameAs(openAi);
        assertThatThrownBy(() -> AiConfiguration.selectClient("unknown", google, router, openAi))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(google, router, openAi);
    }

    @Test
    void defaultSpringBindingKeepsOpenRouter() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(PhotoDraftAiClient.class, () -> mock(PhotoDraftAiClient.class));
            context.registerBean("openRouterPhotoDraftAiClient", OpenRouterPhotoDraftAiClient.class,
                    () -> mock(OpenRouterPhotoDraftAiClient.class));
            context.registerBean(OpenAiPhotoDraftClient.class, () -> mock(OpenAiPhotoDraftClient.class));
            context.register(AiConfiguration.class);
            context.refresh();
            assertThat(context.getBean("activePhotoDraftAiClient"))
                    .isSameAs(context.getBean("openRouterPhotoDraftAiClient"));
        }
    }

    @Test
    void openAiTransportDoesNotFollowRedirects() throws Exception {
        var redirected = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/start", request -> {
            try (request) {
                request.getResponseHeaders().set("Location", "/target");
                request.sendResponseHeaders(307, -1);
            }
        });
        server.createContext("/target", request -> {
            try (request) {
                redirected.incrementAndGet();
                request.sendResponseHeaders(200, -1);
            }
        });
        server.start();
        try {
            var response = new AiConfiguration().openAiPhotoDraftRestClient().post()
                    .uri("http://127.0.0.1:" + server.getAddress().getPort() + "/start")
                    .retrieve().toBodilessEntity();
            assertThat(response.getStatusCode().value()).isEqualTo(307);
            assertThat(redirected.get()).isZero();
        } finally {
            server.stop(0);
        }
    }
}
