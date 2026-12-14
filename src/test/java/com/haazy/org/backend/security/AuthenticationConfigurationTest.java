package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

@SpringBootTest
class AuthenticationConfigurationTest {

    @Test
    void jwtApplicationDoesNotProvisionAnUnusedDefaultAccount(@Autowired ApplicationContext context) {
        assertThat(context.getBeanNamesForType(InMemoryUserDetailsManager.class)).isEmpty();
    }
}
