package com.haazy.org.backend.security;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 클라이언트 IP 판별에 쓰는 IP 리터럴 정규화.
 * HTTP 인증 제한(AuthRequestLimiter)과 채팅 WebSocket 제한(ChatSessionExpiry)이 같은 규칙으로
 * 신뢰 프록시(app.auth.trusted-proxy)와 X-Real-IP를 해석하도록 한곳에 둔다.
 */
public final class IpAddresses {

    private static final String IPV4_OCTET = "(?:25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])";
    private static final Pattern IPV4_LITERAL = Pattern.compile(IPV4_OCTET + "(?:\\." + IPV4_OCTET + "){3}");
    private static final Pattern IPV6_CHARACTERS = Pattern.compile("[0-9a-fA-F:.]+");

    private IpAddresses() {
    }

    /**
     * IP 리터럴을 표준 표기로 바꾼다. 예: {@code ::1} → {@code 0:0:0:0:0:0:0:1}.
     * 호스트 이름이나 잘못된 값은 DNS 조회 없이 null을 반환한다.
     */
    public static String normalize(String address) {
        if (address == null || address.length() > 45) {
            return null;
        }
        int colon = address.lastIndexOf(':');
        if (colon < 0) {
            return IPV4_LITERAL.matcher(address).matches() ? address : null;
        }
        if (!IPV6_CHARACTERS.matcher(address).matches()
                || (address.indexOf('.') >= 0 && !IPV4_LITERAL.matcher(address.substring(colon + 1)).matches())) {
            return null;
        }
        try {
            return InetAddress.getByName(address).getHostAddress();
        } catch (UnknownHostException ignored) {
            return null;
        }
    }

    /** 쉼표로 구분한 신뢰 프록시 설정을 정규화한다. IP 리터럴이 아닌 값이 있으면 시작 시 실패한다. */
    public static Set<String> parseTrustedProxies(String trustedProxy) {
        if (trustedProxy == null) {
            return Set.of();
        }
        return Arrays.stream(trustedProxy.split(","))
                .map(String::strip)
                .filter(address -> !address.isEmpty())
                .map(address -> {
                    String normalized = normalize(address);
                    if (normalized == null) {
                        throw new IllegalArgumentException("AUTH_TRUSTED_PROXY must contain only IP literals");
                    }
                    return normalized;
                })
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 직접 연결한 상대가 신뢰 프록시이고 X-Real-IP가 정확히 하나의 유효한 IP이면 그 값을, 아니면 상대 주소를 반환한다.
     *
     * @param peer             직접 연결한 상대 주소
     * @param forwardedHeaders 요청의 X-Real-IP 헤더 값 목록(없으면 null 또는 빈 목록)
     */
    public static String resolveClient(String peer, Set<String> trustedProxies, List<String> forwardedHeaders) {
        String normalizedPeer = normalize(peer);
        if (normalizedPeer == null) {
            return peer;
        }
        if (trustedProxies.contains(normalizedPeer) && forwardedHeaders != null && forwardedHeaders.size() == 1) {
            String forwarded = normalize(forwardedHeaders.get(0));
            if (forwarded != null) {
                return forwarded;
            }
        }
        return normalizedPeer;
    }
}
