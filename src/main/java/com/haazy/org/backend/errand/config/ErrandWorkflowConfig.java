package com.haazy.org.backend.errand.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;

@Configuration
public class ErrandWorkflowConfig {
    @Bean @ConditionalOnMissingBean(Clock.class)
    public Clock errandWorkflowClock() {return Clock.systemUTC();}
}
