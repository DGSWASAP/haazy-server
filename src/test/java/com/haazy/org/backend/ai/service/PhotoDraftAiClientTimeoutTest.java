package com.haazy.org.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.ai.dto.AiPostDto.PostType;
import com.haazy.org.backend.ai.service.ImagePreprocessor.PreparedImage;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class PhotoDraftAiClientTimeoutTest {

    @Test
    @Timeout(10)
    void timeoutWhileReadingHttp200JsonBodyReturnsTimeoutInsteadOfInvalidResponse() throws Exception {
        var headersSent = new CountDownLatch(1);
        var releaseResponse = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();
        HttpServer provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.setExecutor(executor);
        provider.createContext("/v1beta/models/gemma-4-31b-it:generateContent", exchange -> {
            try {
                exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, 0);
                // Deliver valid headers and a partial JSON document, then stall the body.
                exchange.getResponseBody().write("{\"candidates\":[".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                headersSent.countDown();
                try {
                    releaseResponse.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            } finally {
                exchange.close();
            }
        });

        try {
            provider.start();
            var factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(Duration.ofSeconds(2));
            factory.setReadTimeout(Duration.ofMillis(200));
            RestClient rest = RestClient.builder()
                    .baseUrl("http://127.0.0.1:" + provider.getAddress().getPort() + "/v1beta")
                    .requestFactory(factory)
                    .build();
            var client = new PhotoDraftAiClient(rest, new ObjectMapper(), "local-test-only", "gemma-4-31b-it");

            assertThatThrownBy(() -> client.generate(
                    new PreparedImage("image/jpeg", "dGVzdA=="), PostType.COMMUNITY, ""))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AI_TIMEOUT);
                        assertThat(error.getCause()).isNull();
                    });
            assertThat(headersSent.getCount()).isZero();
        } finally {
            releaseResponse.countDown();
            provider.stop(0);
            executor.shutdownNow();
            executor.awaitTermination(2, TimeUnit.SECONDS);
        }
    }
}
