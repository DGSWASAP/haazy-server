package com.haazy.org;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

// JWT and the application account service handle authentication. No generated in-memory user is needed.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
public class HaazyBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(HaazyBackendApplication.class, args);
    }

}
