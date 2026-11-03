package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class AuthRequestLimiterTest {

    @Test
    void changingAnUntrustedForwardingHeaderDoesNotBypassTheMailLimit() {
        var limiter = new AuthRequestLimiter("10.0.0.1");
        for (int i = 0; i < 30; i++) {
            limiter.checkEmailSend(request("192.0.2.1", "198.51.100." + (i + 1)));
        }
        assertThatThrownBy(() -> limiter.checkEmailSend(request("192.0.2.1", "198.51.100.100")))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.AUTH_RATE_LIMITED));
    }

    @Test
    void anAttackerCannotBlockTheAccountFromAnotherAddress() {
        var limiter = new AuthRequestLimiter("10.0.0.1");
        for (int i = 0; i < 10; i++) {
            limiter.checkPasswordLogin(request("10.0.0.1", "198.51.100.1"), "owner@example.com");
        }
        assertThatThrownBy(() -> limiter.checkPasswordLogin(
                request("10.0.0.1", "198.51.100.1"), "owner@example.com"))
                .isInstanceOf(BusinessException.class);
        limiter.checkPasswordLogin(request("10.0.0.1", "198.51.100.100"), "owner@example.com");
    }

    private static MockHttpServletRequest request(String peer, String forwarded) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        request.addHeader("X-Real-IP", forwarded);
        return request;
    }
}
