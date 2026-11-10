package com.haazy.org.backend.config;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /** 서버 ↔ 클라이언트 STOMP heartbeat 주기(ms). 3번 연속 놓치면 브로커가 세션을 정리한다. */
    private static final long HEARTBEAT_INTERVAL_MS = 10_000;

    @Value("${cors.allowed-origins:http://localhost:3000,http://localhost:5173,http://127.0.0.1:3000,http://127.0.0.1:5173}")
    private String[] allowedOrigins;

    /**
     * 수신자별 송신 버퍼 한도. 메시지 1건은 최대 수 KB(내용 1000자 + 메타)이므로
     * 모바일/저속 회선에서 버스트가 와도 버퍼가 넘치지 않도록 넉넉하게 잡는다.
     */
    @Value("${chat.websocket.send-buffer-limit:524288}")
    private int sendBufferLimit;

    @Value("${chat.websocket.send-time-limit-ms:20000}")
    private int sendTimeLimitMs;

    private ThreadPoolTaskScheduler heartbeatScheduler;

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(16 * 1024)
                .setSendBufferSizeLimit(sendBufferLimit)
                .setSendTimeLimit(sendTimeLimitMs)
                .setTimeToFirstMessage(10_000);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue")
                .setHeartbeatValue(new long[] {HEARTBEAT_INTERVAL_MS, HEARTBEAT_INTERVAL_MS})
                .setTaskScheduler(heartbeatScheduler());
        registry.setApplicationDestinationPrefixes("/app");
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.setPreserveReceiveOrder(true);
        registry.addEndpoint("/ws")           // 순수 WebSocket (Postman, 브라우저 파일 직접 열기)
                .setAllowedOrigins(allowedOrigins);
        registry.addEndpoint("/ws-sockjs")    // SockJS fallback (브라우저)
                .setAllowedOrigins(allowedOrigins)
                .withSockJS();
    }

    /**
     * STOMP heartbeat 송수신 점검 전용 스케줄러.
     * 빈으로 등록하면 TaskScheduler 빈이 여러 개가 되어 @Scheduled 작업이 쓸 스케줄러 선택이 모호해지므로,
     * 이 설정 클래스가 직접 만들고 종료 시 정리한다.
     */
    private ThreadPoolTaskScheduler heartbeatScheduler() {
        if (heartbeatScheduler == null) {
            ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("stomp-heartbeat-");
            scheduler.setDaemon(true);
            scheduler.setRemoveOnCancelPolicy(true);
            scheduler.initialize();
            heartbeatScheduler = scheduler;
        }
        return heartbeatScheduler;
    }

    @PreDestroy
    void shutdownHeartbeatScheduler() {
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdown();
        }
    }
}
