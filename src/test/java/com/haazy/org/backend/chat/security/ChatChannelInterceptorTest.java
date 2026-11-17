package com.haazy.org.backend.chat.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.security.AccessSessionValidator;
import com.haazy.org.backend.security.JwtPrincipal;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.MalformedJwtException;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

class ChatChannelInterceptorTest {

    private JwtProvider jwtProvider;
    private UserRepository userRepository;
    private ChatRoomRepository chatRoomRepository;
    private ChatChannelInterceptor interceptor;

    @BeforeEach
    void setUp() {
        jwtProvider = mock(JwtProvider.class);
        userRepository = mock(UserRepository.class);
        lenient().when(userRepository.existsByIdAndSecurityVersion(1L, 0L)).thenReturn(true);
        chatRoomRepository = mock(ChatRoomRepository.class);
        interceptor = new ChatChannelInterceptor(jwtProvider, userRepository, chatRoomRepository, mock(ChatSessionExpiry.class), new AccessSessionValidator(null, true));
    }

    private Message<byte[]> frame(StompCommand command, String destination,
                                  String authorization, StompUser user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        if (destination != null) {
            accessor.setDestination(destination);
        }
        if (authorization != null) {
            accessor.addNativeHeader("Authorization", authorization);
        }
        if (user != null) {
            accessor.setUser(user);
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private void room(Long id, String... participants) {
        org.mockito.Mockito.lenient().when(chatRoomRepository.hasMember(id,1L)).thenReturn(Set.of(participants).contains("a@x.com"));
    }

    @Test
    void connectWithoutTokenIsRejected() {
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, null, null, null), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void connectWithInvalidTokenIsRejected() {
        when(jwtProvider.parseClaims("bad")).thenThrow(new MalformedJwtException("bad"));
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.CONNECT, null, "Bearer bad", null), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void connectWithValidTokenAndEmailCaseDifferenceSetsDatabaseUser() {
        Claims claims = mock(Claims.class);
        when(jwtProvider.parseClaims("good")).thenReturn(claims);
        when(jwtProvider.getPrincipal(claims)).thenReturn(new JwtPrincipal(1L, "A@X.COM", "USER"));
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        when(user.getEmail()).thenReturn("a@x.com");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(jwtProvider.matchesSecurityVersion(claims, user)).thenReturn(true);
        when(claims.getExpiration()).thenReturn(Date.from(Instant.now().plusSeconds(60)));

        Message<?> result = interceptor.preSend(
                frame(StompCommand.CONNECT, null, "Bearer good", null), null);

        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(result);
        assertThat(accessor.getUser()).isNotNull();
        assertThat(accessor.getUser().getName()).isEqualTo("a@x.com");
    }

    @Test
    void sendWithoutLoginIsRejected() {
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SEND, "/app/chat.1", null, null), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void participantCanSubscribeAndSend() {
        room(1L, "a@x.com", "b@x.com");
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);
        assertThat(interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/topic/chat.1", null, user), null)).isNotNull();
        assertThat(interceptor.preSend(
                frame(StompCommand.SEND, "/app/chat.1", null, user), null)).isNotNull();
    }

    @Test
    void nonParticipantCannotSubscribeOrSend() {
        room(1L, "b@x.com", "c@x.com");
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/topic/chat.1", null, user), null))
                .isInstanceOf(MessagingException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SEND, "/app/chat.1", null, user), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void unknownRoomAndUnknownDestinationAreRejected() {
        when(chatRoomRepository.hasMember(any(), any())).thenReturn(false);
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SEND, "/app/chat.99", null, user), null))
                .isInstanceOf(MessagingException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/topic/other", null, user), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void loggedInUserCanSubscribeToTheirOwnErrorQueueWithoutBeingARoomParticipant() {
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);

        assertThat(interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/user/queue/chat.error", null, user), null)).isNotNull();
    }

    @Test
    void evenAnAuthenticatedUserCannotSubscribeToGlobalErrors() {
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, "/topic/chat.error", null, user), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void sendIsRateLimitedBeforeAnyDatabaseLookup() {
        room(1L, "a@x.com", "b@x.com");
        ChatChannelInterceptor limited = new ChatChannelInterceptor(jwtProvider, userRepository,
                chatRoomRepository, mock(ChatSessionExpiry.class), new AccessSessionValidator(null, true), 0.001, 2);
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);

        assertThat(limited.preSend(frame(StompCommand.SEND, "/app/chat.1", null, user), null)).isNotNull();
        assertThat(limited.preSend(frame(StompCommand.SEND, "/app/chat.1", null, user), null)).isNotNull();
        assertThatThrownBy(() -> limited.preSend(frame(StompCommand.SEND, "/app/chat.1", null, user), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void secondConnectOnAnAuthenticatedSocketIsRejected() {
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);

        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.CONNECT, null, "Bearer another-valid-token", user), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void sessionValidityIsCheckedOnTheFirstFrameAndCachedBrieflyAfterwards() {
        room(1L, "a@x.com");
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);

        for (int i = 0; i < 5; i++) {
            interceptor.preSend(frame(StompCommand.SEND, "/app/chat.1", null, user), null);
        }

        org.mockito.Mockito.verify(userRepository, org.mockito.Mockito.times(1))
                .existsByIdAndSecurityVersion(1L, 0L);
    }

    @Test
    void frameFromARevokedSessionIsRejected() {
        room(1L, "a@x.com");
        when(userRepository.existsByIdAndSecurityVersion(1L, 0L)).thenReturn(false);
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);

        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SEND, "/app/chat.1", null, user), null))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void membershipIsCachedSoRepeatedSendsDoNotHitTheDatabaseEveryTime() {
        room(1L, "a@x.com");
        StompUser user = new StompUser(1L, "a@x.com", Instant.now().plusSeconds(60), 0, null);

        for (int i = 0; i < 5; i++) {
            interceptor.preSend(frame(StompCommand.SEND, "/app/chat.1", null, user), null);
        }

        org.mockito.Mockito.verify(chatRoomRepository, org.mockito.Mockito.times(1))
                .hasMember(1L, 1L);
    }

    @Test
    void connectRejectedByTheFinalCheckClosesTheAlreadyRegisteredSocket() {
        Claims claims = mock(Claims.class);
        when(jwtProvider.parseClaims("good")).thenReturn(claims);
        when(jwtProvider.getPrincipal(claims)).thenReturn(new JwtPrincipal(1L, "a@x.com", "USER"));
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        when(user.getEmail()).thenReturn("a@x.com");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(jwtProvider.matchesSecurityVersion(claims, user)).thenReturn(true);
        when(claims.getExpiration()).thenReturn(Date.from(Instant.now().plusSeconds(60)));
        // 등록(schedule) 이후 재확인 단계에서 보안 버전이 바뀐 상황
        when(userRepository.existsByIdAndSecurityVersion(1L, 0L)).thenReturn(false);
        ChatSessionExpiry expiry = mock(ChatSessionExpiry.class);
        ChatChannelInterceptor strict = new ChatChannelInterceptor(jwtProvider, userRepository,
                chatRoomRepository, expiry, new AccessSessionValidator(null, true));

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setSessionId("socket-1");
        accessor.addNativeHeader("Authorization", "Bearer good");
        accessor.setLeaveMutable(true);
        Message<byte[]> connect = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> strict.preSend(connect, null)).isInstanceOf(MessagingException.class);
        org.mockito.Mockito.verify(expiry).closeSocket("socket-1", "Session revoked");
    }
    @Test
    void readReceiptsAndPrivateQueuesAreScopedToTheAuthenticatedUser() {
        room(1L,"a@x.com","b@x.com");
        var user=new StompUser(1L,"a@x.com",Instant.now().plusSeconds(60),0,null);
        assertThat(interceptor.preSend(frame(StompCommand.SUBSCRIBE,"/topic/chat.1.reads",null,user),null)).isNotNull();
        assertThat(interceptor.preSend(frame(StompCommand.SUBSCRIBE,"/user/queue/chat.acks",null,user),null)).isNotNull();
        assertThat(interceptor.preSend(frame(StompCommand.SUBSCRIBE,"/user/queue/chat.errors",null,user),null)).isNotNull();
        assertThatThrownBy(()->interceptor.preSend(frame(StompCommand.SUBSCRIBE,"/user/b@x.com/queue/chat.errors",null,user),null)).isInstanceOf(MessagingException.class);
        assertThatThrownBy(()->interceptor.preSend(frame(StompCommand.SUBSCRIBE,"/topic/chat.error",null,user),null)).isInstanceOf(MessagingException.class);
    }
    @Test
    void cachedMembershipDoesNotPassToANewIdWithTheSameEmail() {
        room(1L,"a@x.com");
        when(userRepository.existsByIdAndSecurityVersion(2L,0L)).thenReturn(true);
        var old=new StompUser(1L,"a@x.com",Instant.now().plusSeconds(60),0,null);
        var rejoined=new StompUser(2L,"a@x.com",Instant.now().plusSeconds(60),0,null);
        assertThat(interceptor.preSend(frame(StompCommand.SUBSCRIBE,"/topic/chat.1",null,old),null)).isNotNull();
        assertThatThrownBy(()->interceptor.preSend(frame(StompCommand.SUBSCRIBE,"/topic/chat.1",null,rejoined),null)).isInstanceOf(MessagingException.class);
        org.mockito.Mockito.verify(chatRoomRepository).hasMember(1L,2L);
    }

    @Test
    void fullCacheDropsOnlyExpiredEntriesAndKeepsLiveOnes() {
        var cache = new java.util.concurrent.ConcurrentHashMap<String, Long>();
        cache.put("expired", 0L);
        cache.put("live", 90L);

        ChatChannelInterceptor.putBounded(cache, "new", 100L, 50L, 2);

        assertThat(cache).containsOnlyKeys("live", "new");
    }

    @Test
    void cacheFullOfLiveEntriesIsClearedToKeepTheMemoryBound() {
        var cache = new java.util.concurrent.ConcurrentHashMap<String, Long>();
        cache.put("a", 90L);
        cache.put("b", 95L);

        ChatChannelInterceptor.putBounded(cache, "new", 100L, 50L, 2);

        assertThat(cache).containsOnlyKeys("new");
    }

    @Test
    void refreshingAnExistingEntryInAFullCacheKeepsTheOtherLiveEntries() {
        var cache = new java.util.concurrent.ConcurrentHashMap<String, Long>();
        cache.put("a", 90L);
        cache.put("b", 95L);

        ChatChannelInterceptor.putBounded(cache, "a", 100L, 50L, 2);

        assertThat(cache).containsOnlyKeys("a", "b");
        assertThat(cache).containsEntry("a", 100L);
    }
}
