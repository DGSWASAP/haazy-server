package com.haazy.org.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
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

    @Test
    void fullLoginBucketsAllowNewClientsWithoutResettingOtherRules() {
        var limiter = new AuthRequestLimiter("");
        var knownClient = request("192.0.2.1", "");
        for (int i = 0; i < 30; i++) {
            limiter.checkEmailSend(knownClient);
        }
        for (int i = 0; i < 2_100; i++) {
            var source = request("2001:db8::" + Integer.toHexString(i), "");
            for (int j = 0; j < 10; j++) {
                limiter.checkPasswordLogin(source, "account" + j + "@example.com");
            }
        }

        var newClient = request("192.0.2.2", "");
        limiter.checkPasswordLogin(newClient, "new@example.com");
        limiter.checkEmailSend(newClient);
        assertThatThrownBy(() -> limiter.checkEmailSend(knownClient))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void expiredBucketsAreReclaimedAtCapacityWithoutResettingAnUnexpiredClient() {
        var clock = new AtomicLong();
        var limiter = new AuthRequestLimiter("", clock::get);
        for (int i = 0; i < 2_000; i++) {
            var source = request("2001:db8::" + Integer.toHexString(i), "");
            limiter.checkEmailSend(source);
            limiter.checkEmailConfirm(source);
            for (int j = 0; j < 3; j++) {
                limiter.checkPasswordLogin(source, "member" + j + "@dgsw.hs.kr");
            }
            limiter.checkGoogleLogin(source);
            limiter.checkPasswordChange(source, i % 1_000);
            limiter.checkGoogleLink(source, i % 1_000);
            limiter.checkTokenRefresh(source);
        }

        var expiredClient = request("2001:db8::7cf", "");
        for (int i = 1; i < 30; i++) {
            limiter.checkEmailSend(expiredClient);
        }

        clock.addAndGet(Duration.ofMinutes(5).toNanos());
        var activeClient = request("192.0.2.1", "");
        for (int i = 0; i < 30; i++) {
            limiter.checkEmailSend(activeClient);
        }

        clock.addAndGet(Duration.ofMinutes(5).toNanos());
        var newClient = request("192.0.2.2", "");
        limiter.checkEmailSend(newClient);
        limiter.checkEmailConfirm(newClient);
        limiter.checkPasswordLogin(newClient, "new@dgsw.hs.kr");
        limiter.checkGoogleLogin(newClient);
        limiter.checkPasswordChange(newClient, 2_000L);
        limiter.checkGoogleLink(newClient, 2_000L);
        limiter.checkTokenRefresh(newClient);
        limiter.checkEmailSend(expiredClient);
        assertThatThrownBy(() -> limiter.checkEmailSend(activeClient))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AUTH_RATE_LIMITED));
    }

    @Test
    void passwordProofLimitFollowsTheUserAcrossAddresses() {
        var limiter = new AuthRequestLimiter("");
        for (int i = 1; i <= 5; i++) {
            limiter.checkPasswordChange(request("192.0.2." + i, ""), 1L);
        }
        var anotherAddress = request("192.0.2.6", "");
        assertThatThrownBy(() -> limiter.checkPasswordChange(anotherAddress, 1L))
                .isInstanceOf(BusinessException.class);
        limiter.checkPasswordChange(anotherAddress, 2L);
    }

    @Test
    void acceptsMultipleCanonicalProxyAddressesAndRejectsAbbreviatedIpv4() {
        var limiter = new AuthRequestLimiter("10.0.0.1, 2001:db8::1");
        for (int i = 0; i < 30; i++) {
            limiter.checkEmailSend(request("2001:db8:0:0:0:0:0:1", "127.1"));
        }
        assertThatThrownBy(() -> limiter.checkEmailSend(request("2001:db8::1", "127.1")))
                .isInstanceOf(BusinessException.class);
        limiter.checkEmailSend(request("2001:db8::1", "127.0.0.1"));
        limiter.checkEmailSend(request("10.0.0.1", "198.51.100.1"));
    }

    private static MockHttpServletRequest request(String peer, String forwarded) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        request.addHeader("X-Real-IP", forwarded);
        return request;
    }
}
