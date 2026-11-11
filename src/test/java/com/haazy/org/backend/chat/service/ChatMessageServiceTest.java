package com.haazy.org.backend.chat.service;

import static org.assertj.core.api.Assertions.*;
import com.haazy.org.backend.chat.dto.*;
import com.haazy.org.backend.chat.entity.ChatMessage;
import com.haazy.org.backend.chat.repository.ChatMessageRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.user.entity.*;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:chat-history-compat;MODE=MariaDB;DB_CLOSE_DELAY=-1")
class ChatMessageServiceTest {
    @Autowired ChatRoomService rooms;
    @Autowired ChatMessageService history;
    @Autowired ChatService chat;
    @Autowired ChatMessageRepository messages;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    User owner,peer;Long room;
    @BeforeEach void seed() {owner=user();peer=user();room=rooms.direct(owner.getId(),peer.getId()).id();}
    @Test void historyForAnInviteeExcludesMessagesSentAtOrBeforeTheInviteInstant() {
        LocalDateTime joined=LocalDateTime.of(2026,1,1,12,0,0,123456000);
        jdbc.update("update chat_room_members set history_cutoff=? where chat_room_id=? and user_id=?",joined,room,peer.getId());
        messages.saveAllAndFlush(List.of(legacy("before",joined.minusNanos(1000)),legacy("same",joined),legacy("after",joined.plusNanos(1000))));
        assertThat(history.getMessages(room,peer.getEmail())).extracting(ChatMessageResponseDto::content).containsExactly("after");
        assertThat(history.sync(room,peer.getId(),0,50).content()).extracting(ChatMessageResponseDto::content).containsExactly("after");
    }
    @Test void historyIsPagedNewestFirstFromTheDatabaseButReturnedOldestFirst() {
        messages.saveAllAndFlush(IntStream.range(0,1005).mapToObj(i->legacy("message-"+i,LocalDateTime.now())).toList());
        var page=history.getMessages(room,peer.getEmail(),5000,null);
        assertThat(page).hasSize(ChatMessageService.MAX_LIMIT);
        assertThat(page.getFirst().content()).isEqualTo("message-5");assertThat(page.getLast().content()).isEqualTo("message-1004");
        var older=history.getMessages(room,peer.getEmail(),20,page.getFirst().id());
        assertThat(older).extracting(ChatMessageResponseDto::content).containsExactly("message-0","message-1","message-2","message-3","message-4");
    }
    @Test void historyWithoutParametersIsCappedAtTheDefaultLimit() {
        messages.saveAllAndFlush(IntStream.range(0,501).mapToObj(i->legacy("message-"+i,LocalDateTime.now())).toList());
        var page=history.getMessages(room,peer.getEmail());
        assertThat(page).hasSize(ChatMessageService.DEFAULT_LIMIT);assertThat(page.getFirst().content()).isEqualTo("message-1");
    }
    @Test void sendMessageRejectsBlankAndOverlongContentAndStripsControlCharacters() {
        long before=messages.count();
        for(String invalid:Arrays.asList("   ",null,"x".repeat(ChatMessage.MAX_CONTENT_LENGTH+1)))
            assertThatThrownBy(()->chat.sendMessage(room,owner.getId(),new ChatMessageRequestDto(peer.getEmail(),invalid,UUID.randomUUID())))
                    .isInstanceOf(BusinessException.class);
        assertThat(messages.count()).isEqualTo(before);
        var sent=chat.sendMessage(room,owner.getId(),new ChatMessageRequestDto(peer.getEmail()," hi\u0000 there\n",UUID.randomUUID()));
        assertThat(sent.content()).isEqualTo("hi there");assertThat(sent.senderId()).isEqualTo(owner.getId());
    }
    ChatMessage legacy(String content,LocalDateTime time) {return ChatMessage.builder().chatRoomId(room).sender(owner.getEmail()).content(content).createdAt(time).build();}
    User user() {return users.saveAndFlush(User.builder().email(UUID.randomUUID()+"@x.test").password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());}
}
