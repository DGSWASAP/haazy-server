package com.haazy.org.backend.chat.service;

import static org.assertj.core.api.Assertions.*;
import com.haazy.org.backend.chat.dto.ChatRoomDto;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.repository.ChatRoomRepository;
import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.user.entity.*;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:chat-room-compat;MODE=MariaDB;DB_CLOSE_DELAY=-1")
class ChatRoomServiceTest {
    @Autowired ChatRoomService service;
    @Autowired ChatRoomRepository rooms;
    @Autowired UserRepository users;
    User owner,member,third,invited;
    @BeforeEach void seed() {owner=user();member=user();third=user();invited=user();}
    @Test void roomWithoutAnyOtherParticipantIsRejected() {
        long before=rooms.count();
        for(Set<String> participants:List.of(Set.<String>of(),Set.of(owner.getEmail().toUpperCase(Locale.ROOT)+" ")))
            assertThatThrownBy(()->service.createRoom(new ChatRoomDto.CreateRequest("혼자",participants),owner.getEmail()))
                    .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(()->service.createRoom(new ChatRoomDto.CreateRequest("혼자",null),owner.getEmail())).isInstanceOf(BusinessException.class);
        assertThat(rooms.count()).isEqualTo(before);
    }
    @Test void nonexistentParticipantIsRejected() {
        long before=rooms.count();String ghost="ghost-"+UUID.randomUUID()+"@x.test";
        assertThatThrownBy(()->service.createRoom(new ChatRoomDto.CreateRequest("유령",Set.of(ghost)),owner.getEmail())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.createRoom(new ChatRoomDto.CreateRequest("유령그룹",Set.of(member.getEmail(),ghost)),owner.getEmail())).isInstanceOf(BusinessException.class);
        assertThat(rooms.count()).isEqualTo(before);
    }
    @Test void participantEmailsAreNormalizedBeforeLookupAndStorage() {
        var created=service.createRoom(new ChatRoomDto.CreateRequest(" 둘만의 방 ",Set.of(" "+member.getEmail().toUpperCase(Locale.ROOT)+" ")),owner.getEmail());
        assertThat(created.participants()).containsExactlyInAnyOrder(owner.getEmail(),member.getEmail());
        assertThat(created.name()).isEqualTo("둘만의 방");
        assertThat(rooms.findById(created.id()).orElseThrow().getCreatorUserId()).isEqualTo(owner.getId());
    }
    @Test void roomNamesWithScriptsOrControlCharactersAreRejected() {
        long before=rooms.count();
        for(String name:List.of("<script>alert(1)</script>","a\u0000b","line\nbreak","rtl\u202Eoverride","   "))
            assertThatThrownBy(()->service.createRoom(new ChatRoomDto.CreateRequest(name,Set.of(member.getEmail())),owner.getEmail())).isInstanceOf(BusinessException.class);
        assertThat(rooms.count()).isEqualTo(before);
    }
    @Test void emojiRoomNamesStillWork() {
        String name="👨‍👩‍👧 가족방 ❤️";
        assertThat(service.createRoom(new ChatRoomDto.CreateRequest(name,Set.of(member.getEmail())),owner.getEmail()).name()).isEqualTo(name);
    }
    @Test void nobodyCanInviteIntoADirectRoom() {
        Long id=service.direct(owner.getId(),member.getId()).id();
        for(User caller:List.of(owner,member))
            assertThatThrownBy(()->service.addParticipant(id,invited.getEmail(),caller.getEmail()))
                    .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CHAT_DIRECT_INVITE_NOT_ALLOWED));
        var room=service.getRoom(id,owner.getId());
        assertThat(room.kind()).isEqualTo(ChatRoom.Kind.DIRECT);
        assertThat(room.participantIds()).containsExactlyInAnyOrder(owner.getId(),member.getId());
        assertThat(service.direct(owner.getId(),member.getId()).id()).isEqualTo(id);
    }
    @Test void nonCreatorCannotInviteIntoARoomThatHasACreator() {
        Long id=service.createRoom(new ChatRoomDto.CreateRequest("그룹",Set.of(member.getEmail(),third.getEmail())),owner.getEmail()).id();
        assertThatThrownBy(()->service.addParticipant(id,invited.getEmail(),member.getEmail()))
                .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }
    @Test void anyParticipantCanInviteIntoALegacyRoomAndBecomesItsCreator() {
        Long id=legacy();service.addParticipant(id,invited.getEmail(),member.getEmail());
        var saved=rooms.findById(id).orElseThrow();
        assertThat(saved.getCreatorEmail()).isEqualTo(member.getEmail());assertThat(saved.getCreatorUserId()).isEqualTo(member.getId());
        assertThat(service.getRoom(id,member.getId()).participantIds()).contains(invited.getId());
    }
    @Test void invitingAnExistingParticipantIntoALegacyRoomDoesNotClaimIt() {
        Long id=legacy();service.addParticipant(id,owner.getEmail(),member.getEmail());
        var saved=rooms.findById(id).orElseThrow();
        assertThat(saved.getCreatorUserId()).isNull();assertThat(saved.getCreatorEmail()).isNull();
        service.addParticipant(id,invited.getEmail(),owner.getEmail());
        assertThat(rooms.findById(id).orElseThrow().getCreatorUserId()).isEqualTo(owner.getId());
    }
    @Test void outsiderCannotInviteIntoALegacyRoom() {
        Long id=legacy();
        assertThatThrownBy(()->service.addParticipant(id,invited.getEmail(),third.getEmail()))
                .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThat(rooms.findById(id).orElseThrow().getCreatorUserId()).isNull();
    }
    @Test void existingDirectRoomIsReusedFromBothDirectionsWithoutChangingItsCreator() {
        Long id=service.direct(owner.getId(),member.getId()).id();long before=rooms.count();
        assertThat(service.direct(member.getId(),owner.getId()).id()).isEqualTo(id);
        assertThat(rooms.count()).isEqualTo(before);assertThat(rooms.findById(id).orElseThrow().getCreatorUserId()).isEqualTo(owner.getId());
    }
    Long legacy() {
        var room=ChatRoom.builder().name("과거 그룹").participants(new HashSet<>(Set.of(owner.getEmail(),member.getEmail())))
                .createdAt(LocalDateTime.now()).build();
        room.initialize(null,ChatRoom.Kind.GROUP,null,null,Set.of(owner.getId(),member.getId()));return rooms.saveAndFlush(room).getId();
    }
    User user() {return users.saveAndFlush(User.builder().email(UUID.randomUUID()+"@x.test").password("unused").name("Tester").nickname("Tester").grade(UserGrade.BRONZE).build());}
}
