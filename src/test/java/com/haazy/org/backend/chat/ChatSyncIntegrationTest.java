package com.haazy.org.backend.chat;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.haazy.org.backend.chat.dto.*;
import com.haazy.org.backend.chat.entity.*;
import com.haazy.org.backend.chat.repository.*;
import com.haazy.org.backend.chat.service.*;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.image.service.ImageProcessor;
import com.haazy.org.backend.lost.entity.*;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import com.haazy.org.backend.point.repository.PointTransactionRepository;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.*;
import com.haazy.org.backend.support.ApiDocumentationAuth;
import com.haazy.org.backend.user.repository.UserRepository;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntFunction;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:chat-sync;MODE=MariaDB;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000")
@AutoConfigureMockMvc
class ChatSyncIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ChatRoomRepository roomRepository;
    @Autowired ChatMessageRepository messages;
    @Autowired ChatPhotoRepository photos;
    @Autowired ChatRoomService rooms;
    @Autowired ChatService chat;
    @Autowired ChatMessageService history;
    @Autowired ChatPhotoService photoService;
    @Autowired ErrandRepository errands;
    @Autowired LostItemRepository lost;
    @Autowired PointTransactionRepository ledger;
    @Autowired ImageProcessor images;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtProvider jwt;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoSpyBean SimpMessagingTemplate broker;
    User owner,peer,outsider;

    @BeforeEach void seed() {
        owner=user("owner-");peer=user("peer-");outsider=user("outside-");
        if(jdbc.queryForObject("select count(*) from categories where id=1",Long.class)==0)
            jdbc.update("insert into categories(id,name,type) values(1,'심부름','ERRAND')");
    }
    @Test void simultaneousOppositeDirectRequestsHaveOneRoomAndGroupsAreNotReused() throws Exception {
        var group=rooms.createRoom(new ChatRoomDto.CreateRequest("그룹",Set.of(peer.getEmail(),outsider.getEmail())),owner.getEmail());
        var ids=concurrent(i->rooms.direct(i%2==0?owner.getId():peer.getId(),i%2==0?peer.getId():owner.getId()).id());
        assertThat(new HashSet<>(ids)).hasSize(1);
        assertThat(ids).doesNotContain(group.id());
        mvc.perform(auth(post("/api/chat/rooms/direct"),owner).content("{\"recipientId\":"+peer.getId()+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(ids.getFirst()))
                .andExpect(jsonPath("$.participantIds").isArray()).andExpect(jsonPath("$.members[0].nickname").exists());
    }
    @Test void inquiriesAreScopedByPostAndDoNotSelectOrMovePoints() throws Exception {
        var post=errands.saveAndFlush(new Errand(owner.getId(),1L,"문의 글","내용",100));
        var second=errands.saveAndFlush(new Errand(owner.getId(),1L,"다른 글","내용",100));
        var ids=concurrent(i->rooms.errandInquiry(post.getId(),peer.getId()).id());
        assertThat(new HashSet<>(ids)).hasSize(1);
        assertThat(rooms.errandInquiry(second.getId(),peer.getId()).id()).isNotEqualTo(ids.getFirst());
        assertThat(errands.findById(post.getId()).orElseThrow().getStatus()).isEqualTo("MATCHING");
        assertThat(errands.findById(post.getId()).orElseThrow().getPerformerId()).isNull();
        assertThat(ledger.balance(owner.getId())).isZero();assertThat(ledger.balance(peer.getId())).isZero();
        mvc.perform(auth(post("/api/chat/rooms/inquiries/errands/"+post.getId()),owner)).andExpect(status().isForbidden());
        jdbc.update("update errands set status='CANCELLED' where id=?",post.getId());
        assertThat(rooms.errandInquiry(post.getId(),peer.getId()).id()).isEqualTo(ids.getFirst());
        mvc.perform(auth(post("/api/chat/rooms/inquiries/errands/"+post.getId()),outsider))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHAT_INQUIRY_NOT_AVAILABLE"));
    }
    @Test void claimingLegacyDirectKeyCannotOverwriteAConcurrentLatestMessage() throws Exception {
        Long room=direct();jdbc.update("update chat_rooms set direct_key=null where id=?",room);
        String key="direct:"+Math.min(owner.getId(),peer.getId())+":"+Math.max(owner.getId(),peer.getId());
        try(var worker=Executors.newSingleThreadExecutor()) {
            Long latest=transaction().execute(status->{
                var stale=roomRepository.findById(room).orElseThrow();
                assertThat(stale.getLastMessageId()).isZero();
                try {
                    Long id=worker.submit(()->text(room,peer,"재사용 중 수신").id()).get(5,TimeUnit.SECONDS);
                    stale.adoptDirectKey(key);return id;
                } catch(Exception failure) {throw new IllegalStateException(failure);}
            });
            var current=roomRepository.findById(room).orElseThrow();
            assertThat(current.getLastMessageId()).isEqualTo(latest);
            assertThat(current.getDirectKey()).isEqualTo(key);
            assertThat(rooms.direct(owner.getId(),peer.getId()).id()).isEqualTo(room);
        }
    }
    @Test void lostItemInquiryUsesServerAuthorAndRequiresOpenPostForNewRoom() throws Exception {
        var item=lost.saveAndFlush(LostItem.builder().authorId(owner.getId()).categoryId(1L).type(LostItemType.LOST)
                .title("분실물").content("설명").location("도서관").occurredDate(LocalDate.now()).build());
        var room=rooms.lostInquiry(item.getId(),peer.getId());
        assertThat(room.participantIds()).containsExactlyInAnyOrder(owner.getId(),peer.getId());
        assertThat(room.kind()).isEqualTo(ChatRoom.Kind.LOST_ITEM);
        jdbc.update("update lost_items set status='COMPLETED' where id=?",item.getId());
        assertThat(rooms.lostInquiry(item.getId(),peer.getId()).id()).isEqualTo(room.id());
        mvc.perform(auth(post("/api/chat/rooms/inquiries/lost-items/"+item.getId()),outsider)).andExpect(status().isConflict());
    }
    @Test void inquiryRoomNamesFollowCurrentSanitizationRulesEvenWhenPostTitleDoesNot() {
        var post=errands.saveAndFlush(new Errand(owner.getId(),1L,"<script>test</script>","내용",100));
        assertThat(rooms.errandInquiry(post.getId(),peer.getId()).name()).isEqualTo("게시글 문의");
        assertThat(errands.findById(post.getId()).orElseThrow().getTitle()).isEqualTo("<script>test</script>");
    }
    @Test void authenticatedSenderUsesPublicNicknameWithoutEmailInResponsesOrNewRows() throws Exception {
        Long room=direct();var key=UUID.randomUUID();
        String path = "/api/chat/rooms/" + room;
        mvc.perform(auth(post(path + "/messages"), owner).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":"hello","requestId":"%s"}
                                """.formatted(key)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.senderId").value(owner.getId())).andExpect(jsonPath("$.senderNickname").value(owner.getNickname()))
                .andExpect(jsonPath("$.username").value("")).andExpect(jsonPath("$.requestId").value(key.toString()))
                .andExpect(jsonPath("$.senderAvailable").value(true));
        assertThat(jdbc.queryForObject("select sender from chat_messages where chat_room_id = ?", String.class, room)).isEmpty();
        mvc.perform(auth(get(path), peer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lastMessage.username").value(""))
                .andExpect(jsonPath("$.lastMessage.senderId").value(owner.getId()));
    }

    @Test void historyHidesLegacyEmailAndPreservesDeletedSenderState() throws Exception {
        Long room = direct();
        messages.saveAndFlush(ChatMessage.builder().chatRoomId(room).sender(owner.getEmail())
                .content("식별되지 않은 이전 메시지").createdAt(LocalDateTime.now()).build());
        text(room, owner, "탈퇴 전 메시지");
        users.deleteById(owner.getId());

        mvc.perform(auth(get("/api/chat/rooms/" + room + "/messages/sync"), peer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].username").value(""))
                .andExpect(jsonPath("$.content[0].senderId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.content[0].senderNickname").value("발신자 정보 없음"))
                .andExpect(jsonPath("$.content[0].senderAvailable").value(false))
                .andExpect(jsonPath("$.content[0].senderAvatarId").value("default"))
                .andExpect(jsonPath("$.content[1].username").value(""))
                .andExpect(jsonPath("$.content[1].senderId").value(owner.getId()))
                .andExpect(jsonPath("$.content[1].senderNickname").value("탈퇴한 사용자"))
                .andExpect(jsonPath("$.content[1].senderAvatarId").value("default"))
                .andExpect(jsonPath("$.content[1].senderAvailable").value(false));
    }
    @Test void duplicateAndConcurrentMessageKeysPersistAndBroadcastOnce() throws Exception {
        Long room=direct();var key=UUID.randomUUID();
        var ids=concurrent(i->chat.sendMessage(room,owner.getId(),new ChatMessageRequestDto("spoofed", "같은 내용",key)).id());
        assertThat(new HashSet<>(ids)).hasSize(1);
        verify(broker,times(1)).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
        send(room,owner,key,"다른 내용").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHAT_REQUEST_CONFLICT"));
        assertThat(jdbc.queryForObject("select count(*) from chat_messages where chat_room_id=?",Long.class,room)).isEqualTo(1);
    }
    @Test void rollbackPublishesNothingAndDoesNotAdvanceLatestMessage() {
        Long room=direct();long before=messages.count();
        var tx=transaction();tx.execute(status->{
            chat.sendMessage(room,owner.getId(),new ChatMessageRequestDto(null,"롤백",UUID.randomUUID()));
            verify(broker,never()).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
            status.setRollbackOnly();return null;
        });
        assertThat(messages.count()).isEqualTo(before);
        assertThat(rooms.getRoom(room,owner.getId()).lastMessageId()).isZero();
        verify(broker,never()).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
    }
    @Test void unreadCountsUseWholeConversationExcludeOwnMessagesAndReadNeverMovesBack() throws Exception {
        Long room=direct();var first=text(room,owner,"첫째");var own=text(room,peer,"내 메시지");var last=text(room,owner,"둘째");
        mvc.perform(auth(get("/api/chat/rooms/"+room+"/messages/sync").param("size","1"),peer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(1)).andExpect(jsonPath("$.hasMore").value(true));
        assertThat(rooms.getRoom(room,peer.getId()).unreadCount()).isEqualTo(2);
        var read=chat.markRead(room,peer.getId(),last.id());
        var stale=chat.markRead(room,peer.getId(),first.id());
        assertThat(stale.lastReadMessageId()).isEqualTo(last.id());assertThat(stale.readAt()).isEqualTo(read.readAt());
        assertThat(rooms.getRoom(room,peer.getId()).unreadCount()).isZero();
        text(room,owner,"새 메시지");assertThat(rooms.getRoom(room,peer.getId()).unreadCount()).isEqualTo(1);
        verify(broker,times(1)).convertAndSend(eq("/topic/chat."+room+".reads"),any(ChatSyncDto.ReadReceipt.class));
        assertThat(own.senderId()).isEqualTo(peer.getId());
    }
    @Test void parallelReadReceiptsKeepTheGreatestVisibleId() throws Exception {
        Long room=direct();var a=text(room,owner,"a");var b=text(room,owner,"b");
        concurrent(i->chat.markRead(room,peer.getId(),i%2==0?a.id():b.id()).lastReadMessageId());
        assertThat(rooms.getRoom(room,peer.getId()).lastReadMessageId()).isEqualTo(b.id());
    }
    @Test void cursorReconnectReturnsMissingMessagesInStableIdOrderWithoutMarkingRead() throws Exception {
        Long room=direct();var a=text(room,owner,"a");var b=text(room,owner,"b");
        var first=history.sync(room,peer.getId(),0,1);assertThat(first.nextCursor()).isEqualTo(a.id());assertThat(first.hasMore()).isTrue();
        var c=text(room,owner,"오프라인 동안");
        var resumed=history.sync(room,peer.getId(),first.nextCursor(),100);
        assertThat(resumed.content()).extracting(ChatMessageResponseDto::id).containsExactly(b.id(),c.id());
        var empty=history.sync(room,peer.getId(),resumed.nextCursor(),100);
        assertThat(empty.content()).isEmpty();assertThat(empty.nextCursor()).isEqualTo(c.id());
        assertThat(rooms.getRoom(room,peer.getId()).unreadCount()).isEqualTo(3);
    }
    @Test void groupInviteHidesOldTextPhotoAndPreviewAndRepeatedInviteKeepsCutoff() throws Exception {
        var third=user("third-");Long room=rooms.createRoom(new ChatRoomDto.CreateRequest("그룹",Set.of(peer.getEmail(),third.getEmail())),owner.getEmail()).id();
        var old=text(room,owner,"숨길 이전 메시지");var photo=photoService.upload(room,owner.getId(),UUID.randomUUID(),image(20,10,Color.BLUE));
        rooms.addParticipant(room,outsider.getEmail(),owner.getEmail());
        assertThat(rooms.getRoom(room,outsider.getId()).lastMessage()).isNull();
        assertThat(history.sync(room,outsider.getId(),0,20).content()).isEmpty();
        mvc.perform(auth(get("/api/chat/rooms/"+room+"/messages/"+photo.id()+"/photo"),outsider)).andExpect(status().isNotFound());
        mvc.perform(auth(put("/api/chat/rooms/"+room+"/read"),outsider).content("{\"lastReadMessageId\":"+old.id()+"}")).andExpect(status().isNotFound());
        var newer=text(room,peer,"새 메시지");rooms.addParticipant(room,outsider.getEmail(),owner.getEmail());
        var result=history.sync(room,outsider.getId(),photo.id(),20);
        assertThat(result.content()).extracting(ChatMessageResponseDto::id).containsExactly(newer.id());
        assertThat(rooms.getRoom(room,outsider.getId()).unreadCount()).isEqualTo(1);
    }
    @Test void repliesKeepTheExactOriginalAndItsIdempotencyKeyAcrossReads() throws Exception {
        var room = direct();
        var first = text(room, owner, "같은 문장");
        var second = text(room, owner, "같은 문장");
        var id = second.id().toString();
        var body = "↪ 「같은 문장」\n답장";
        var key = UUID.randomUUID();
        var path = "/api/chat/rooms/" + room;
        mvc.perform(auth(get(path), peer)).andExpect(jsonPath("$.replyReferenceSupported").value(true));
        mvc.perform(auth(post(path + "/messages"), peer)
                .content("""
                        {"requestId":"%s","content":"↪ 「같은 문장」\\n답장","replyToMessageId":"%s"}
                        """.formatted(key, id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replyToMessageId").value(id))
                .andExpect(jsonPath("$.content").value(body));
        var request = new ChatMessageRequestDto(null, body, key, id);
        var sent = chat.sendMessage(room, peer.getId(), request);
        assertThat(history.getMessages(room, owner.getId(), 10, null).getLast()).isEqualTo(sent);
        assertThat(history.lookup(room, owner.getId(), List.of(sent.id())).getFirst().replyToMessageId()).isEqualTo(id);
        assertThat(history.sync(room, owner.getId(), second.id(), 10).content()).containsExactly(sent);
        assertThat(first.replyToMessageId()).isNull();
        assertThatThrownBy(() -> chat.sendMessage(room, peer.getId(),
                new ChatMessageRequestDto(null, body, key, first.id().toString()))).isInstanceOf(BusinessException.class);
        chat.deleteText(room, second.id(), owner.getId());
        assertThat(chat.sendMessage(room, peer.getId(), request).id()).isEqualTo(sent.id());
        assertThatThrownBy(() -> chat.sendMessage(room, peer.getId(),
                new ChatMessageRequestDto(null, body, UUID.randomUUID(), id))).isInstanceOf(BusinessException.class);
        assertThat(chat.deleteText(room, sent.id(), peer.getId()).replyToMessageId()).isNull();
    }

    @Test void replyRequiresVisibleOriginalInTheSameRoom() {
        var third = user("third-");
        var room = rooms.createRoom(new ChatRoomDto.CreateRequest("그룹", Set.of(peer.getEmail(), third.getEmail())),
                owner.getEmail()).id();
        var hidden = text(room, owner, "초대 전");
        var foreign = text(direct(), owner, "다른 방");
        rooms.addParticipant(room, outsider.getEmail(), owner.getEmail());
        var size = messages.count();
        for (var id : List.of(hidden.id().toString(), foreign.id().toString(), "9223372036854775808", "0", "1.5")) {
            assertThatThrownBy(() -> chat.sendMessage(room, outsider.getId(),
                    new ChatMessageRequestDto(null, "답장", UUID.randomUUID(), id))).isInstanceOf(BusinessException.class);
        }
        assertThat(messages.count()).isEqualTo(size);
    }

    @Test void albumReplyRequiresLiveTargetAndKeepsCaptionReference() throws Exception {
        var room = direct();
        var file = image(12, 15, Color.GREEN);
        var files = List.<org.springframework.web.multipart.MultipartFile>of(file);
        var target = photoService.album(room, owner.getId(), UUID.randomUUID(), files, "원문");
        var id = target.id().toString();
        var key = UUID.randomUUID();
        mvc.perform(multipart("/api/chat/rooms/" + room + "/albums")
                .file(new MockMultipartFile("images", "1.png", "image/png", file.getBytes()))
                .param("requestId", key.toString()).param("content", "답장").param("replyToMessageId", id)
                .header("Authorization", token(peer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replyToMessageId").value(id));
        var sent = photoService.album(room, peer.getId(), key, files, "답장", id);
        assertThatThrownBy(() -> photoService.album(room, peer.getId(), key, files, "답장"))
                .isInstanceOf(BusinessException.class);
        assertThat(chat.deletePhoto(room, sent.id(), peer.getId()).replyToMessageId()).isEqualTo(id);
        chat.deletePhoto(room, target.id(), owner.getId());
        var count = photos.count();
        assertThatThrownBy(() -> photoService.album(room, peer.getId(), UUID.randomUUID(), files, "답장", id))
                .isInstanceOf(BusinessException.class);
        assertThat(photos.count()).isEqualTo(count);
        var other = photoService.album(room, owner.getId(), UUID.randomUUID(), files, "캡션");
        chat.deleteText(room, other.id(), owner.getId());
        assertThatThrownBy(() -> chat.sendMessage(room, peer.getId(),
                new ChatMessageRequestDto(null, "답장", UUID.randomUUID(), other.id().toString())))
                .isInstanceOf(BusinessException.class);
    }

    @Test void lookupPreservesInputOrderAndRejectsAnyUnavailableMessage() throws Exception {
        var third = user("third-");
        Long room = rooms.createRoom(new ChatRoomDto.CreateRequest("그룹", Set.of(peer.getEmail(), third.getEmail())),
                owner.getEmail()).id();
        var hidden = text(room, owner, "초대 전");
        rooms.addParticipant(room, outsider.getEmail(), owner.getEmail());
        var first = text(room, owner, "첫 메시지");
        var second = text(room, peer, "다음 메시지");
        var foreign = text(direct(), owner, "다른 방");
        String path = "/api/chat/rooms/" + room + "/messages/lookup";

        mvc.perform(auth(get(path).param("ids", second.id().toString(), first.id().toString(), second.id().toString()), outsider))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(second.id())).andExpect(jsonPath("$[1].id").value(first.id()));
        for (Long unavailable : List.of(hidden.id(), foreign.id(), Long.MAX_VALUE)) {
            mvc.perform(auth(get(path).param("ids", first.id().toString(), unavailable.toString()), outsider))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CHAT_MESSAGE_NOT_FOUND"));
        }
    }

    @Test void nonMembersAndForeignOrFutureMessageIdsCannotReadWriteOrAcknowledge() throws Exception {
        Long room=direct();var message=text(room,owner,"비공개");Long otherRoom=rooms.direct(peer.getId(),outsider.getId()).id();
        mvc.perform(auth(get("/api/chat/rooms/"+room),outsider)).andExpect(status().isForbidden());
        send(room,outsider,UUID.randomUUID(),"침입").andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/chat/rooms/"+room+"/messages/sync"),outsider)).andExpect(status().isForbidden());
        mvc.perform(auth(put("/api/chat/rooms/"+otherRoom+"/read"),peer).content("{\"lastReadMessageId\":"+message.id()+"}")).andExpect(status().isNotFound());
        mvc.perform(auth(put("/api/chat/rooms/"+room+"/read"),peer).content("{\"lastReadMessageId\":999999999}")).andExpect(status().isNotFound());
        mvc.perform(multipart("/api/chat/rooms/"+room+"/photos").file(new MockMultipartFile("image","bad.png","image/png",new byte[]{1}))
                .param("requestId",UUID.randomUUID().toString()).header("Authorization",token(outsider))).andExpect(status().isForbidden());
        mvc.perform(get("/api/chat/rooms/"+room+"/messages/sync")).andExpect(status().isUnauthorized());
    }
    @Test void rejoiningWithTheSameEmailDoesNotInheritMembershipOrSenderIdentity() throws Exception {
        Long room=direct();var sent=text(room,owner,"이전 계정");String email=owner.getEmail();Long oldId=owner.getId();users.deleteById(oldId);
        var replacement=users.saveAndFlush(User.builder().email(email).password("unused").name("새 계정").nickname("새 계정").grade(UserGrade.BRONZE).build());
        mvc.perform(auth(get("/api/chat/rooms/"+room),replacement)).andExpect(status().isForbidden());
        send(room,replacement,UUID.randomUUID(),"권한 위장").andExpect(status().isForbidden());
        var restored=history.sync(room,peer.getId(),0,20).content().getFirst();
        assertThat(restored.senderId()).isEqualTo(oldId);assertThat(restored.senderAvailable()).isFalse();assertThat(restored.senderNickname()).isEqualTo("탈퇴한 사용자");
        assertThat(roomRepository.hasMember(room,replacement.getId())).isFalse();
        assertThat(sent.senderId()).isNotEqualTo(replacement.getId());
    }
    @Test void onlyTheSenderCanDeleteVisibleTextWithinTwentyMinutesAndRetriesKeepTheTombstone() throws Exception {
        var room = direct();
        var key = UUID.randomUUID();
        var sent = chat.sendMessage(room,owner.getId(),new ChatMessageRequestDto("", "첫 메시지", key));
        var url = "/api/chat/rooms/" + room + "/messages/" + sent.id() + "/text";
        mvc.perform(auth(delete(url),peer)).andExpect(status().isForbidden());
        mvc.perform(auth(delete(url),outsider)).andExpect(status().isForbidden());
        var other = rooms.direct(owner.getId(),outsider.getId()).id();
        mvc.perform(auth(delete("/api/chat/rooms/"+other+"/messages/"+sent.id()+"/text"),owner))
                .andExpect(status().isNotFound());
        assertThat(sent.textDeleteUntil()).isPositive();
        mvc.perform(auth(delete(url),owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.contentDeletedAt").exists())
                .andExpect(jsonPath("$.content").value("삭제된 메시지"))
                .andExpect(jsonPath("$.revision").value(1));
        jdbc.update("update chat_messages set created_at=? where id=?",LocalDateTime.now().minusMinutes(21),sent.id());
        mvc.perform(auth(delete(url),owner)).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        send(room,owner,key,"첫 메시지").andExpect(status().isConflict());
        assertThat(history.lookup(room,peer.getId(),List.of(sent.id())).getFirst().content()).isEqualTo("삭제된 메시지");
        assertThat(rooms.getRoom(room,peer.getId()).lastMessage().contentDeletedAt()).isNotNull();
        verify(broker,times(2)).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
        var expired = text(room,owner,"시간 초과");
        jdbc.update("update chat_messages set created_at=? where id=?",LocalDateTime.now().minusMinutes(21),expired.id());
        mvc.perform(auth(delete("/api/chat/rooms/"+room+"/messages/"+expired.id()+"/text"),owner))
                .andExpect(status().isForbidden());
        assertThat(messages.findById(expired.id()).orElseThrow().getContent()).isEqualTo("시간 초과");
    }

    @Test void deletionIncludesTheExactTwentyMinuteBoundaryAndRejectsFutureMessages() {
        var start = LocalDateTime.of(2026,12,17,23,51,0,123456000);
        for (var kind : ChatMessage.Kind.values()) {
            var row = ChatMessage.sent(1L, 2L, UUID.randomUUID().toString(), "글", kind, start);
            assertThat(row.canDeleteAt(start.minusNanos(1))).isFalse();
            assertThat(row.canDeleteAt(start)).isTrue();
            assertThat(row.canDeleteAt(start.plusMinutes(20))).isTrue();
            assertThat(row.canDeleteAt(start.plusMinutes(20).plusNanos(1))).isFalse();
        }
    }

    @Test void bothRoutesShareTheDeadlineAndDeletionDoesNotRenewIt() throws Exception {
        var room = direct();
        var root = "/api/chat/rooms/" + room + "/messages/";
        var file = image(8,9,Color.BLUE);
        var plain = text(room,owner,"일반 글");
        var single = photoService.upload(room,owner.getId(),UUID.randomUUID(),file);
        var album = photoService.album(room,owner.getId(),UUID.randomUUID(),List.of(file,file),"설명");
        var sent = LocalDateTime.now().minusMinutes(19).withNano(0);
        for (var id : List.of(plain.id(), single.id(), album.id())) {
            jdbc.update("update chat_messages set created_at=? where id=?",sent,id);
        }
        long deadline = sent.plusMinutes(20).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        var rows = history.lookup(room, peer.getId(), List.of(plain.id(),single.id(),album.id()));
        assertThat(rows).extracting(ChatMessageResponseDto::textDeleteUntil).containsExactly(deadline,null,deadline);
        assertThat(rows).extracting(ChatMessageResponseDto::photoDeleteUntil).containsExactly(null,deadline,deadline);
        mvc.perform(auth(get("/api/chat/rooms/"+room),owner)).andExpect(jsonPath("$.serverTimeMs").isNumber());
        mvc.perform(auth(delete(root+plain.id()+"/text"),owner)).andExpect(status().isOk());
        mvc.perform(auth(delete(single.photo().url()),owner)).andExpect(status().isOk());
        mvc.perform(auth(delete(album.photo().url()),peer)).andExpect(status().isForbidden());
        mvc.perform(auth(delete(root+album.id()+"/text"),owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.photoDeleteUntil").value(deadline))
                .andExpect(jsonPath("$.textDeleteUntil").doesNotExist());
        for (var id : List.of(single.id(), album.id())) {
            jdbc.update("update chat_messages set created_at=? where id=?",sent.minusMinutes(2),id);
        }
        mvc.perform(auth(delete(single.photo().url()),owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1));
        mvc.perform(auth(delete(single.photo().url()),peer)).andExpect(status().isForbidden());
        mvc.perform(auth(delete(album.photo().url()),owner)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CHAT_PHOTO_DELETE_EXPIRED"));
        mvc.perform(auth(get(album.additionalPhotos().getFirst().url()),peer)).andExpect(status().isOk());
        mvc.perform(auth(get(album.photo().url()),peer)).andExpect(status().isOk());
    }

    @Test void singlePhotoAndAlbumCaptionCannotBeDeletedAfterTheDeadline() throws Exception {
        var room = direct();
        var file = image(7,9,Color.RED);
        var single = photoService.upload(room,owner.getId(),UUID.randomUUID(),file);
        var album = photoService.album(room,owner.getId(),UUID.randomUUID(),List.of(file,file),"보존");
        var other = rooms.direct(owner.getId(),outsider.getId()).id();
        mvc.perform(auth(delete("/api/chat/rooms/"+other+"/messages/"+single.id()+"/photo"),owner))
                .andExpect(status().isNotFound());
        for (var id : List.of(single.id(), album.id())) {
            jdbc.update("update chat_messages set created_at=? where id=?",LocalDateTime.now().minusMinutes(21),id);
        }
        mvc.perform(auth(delete(single.photo().url()),owner)).andExpect(status().isForbidden());
        mvc.perform(auth(delete("/api/chat/rooms/"+room+"/messages/"+album.id()+"/text"),owner))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CHAT_TEXT_DELETE_EXPIRED"));
        assertThat(messages.findById(album.id()).orElseThrow().getContent()).isEqualTo("보존");
    }

    @Test void aCaptionAndOrderedImagesAreOneMessageWithOneReceiptAndOneRequestKey() throws Exception {
        var room = direct();
        var key = UUID.randomUUID();
        var first = image(12,15,Color.GREEN);
        var last = image(40,20,Color.BLUE);
        var files = List.<org.springframework.web.multipart.MultipartFile>of(first,last);
        var base = "/api/chat/rooms/"+room;
        mvc.perform(auth(get(base),peer)).andExpect(jsonPath("$.albumSupported").value(true));
        mvc.perform(multipart(base+"/albums")
                .file(new MockMultipartFile("images","1.png","image/png",first.getBytes()))
                .file(new MockMultipartFile("images","2.png","image/png",last.getBytes()))
                .param("requestId",key.toString()).param("content","  안녕하세요  ").header("Authorization",token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("PHOTO"))
                .andExpect(jsonPath("$.photo.width").value(12))
                .andExpect(jsonPath("$.additionalPhotos[0].width").value(40))
                .andExpect(jsonPath("$.content").value("안녕하세요"));
        var result = photoService.album(room,owner.getId(),key,files,"안녕하세요");
        var extra = result.additionalPhotos().getFirst().url();
        assertThat(history.sync(room,peer.getId(),0,10).content()).containsExactly(result);
        assertThat(rooms.getRoom(room,peer.getId()).unreadCount()).isEqualTo(1);
        mvc.perform(auth(get(extra),peer)).andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andExpect(content().bytes(images.prepare(last,2048).bytes()));
        mvc.perform(auth(get(extra),outsider)).andExpect(status().isForbidden());
        assertThatThrownBy(() -> photoService.album(room,owner.getId(),key,files.reversed(),"안녕하세요"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> photoService.album(room,owner.getId(),key,files,"다른 글"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> photoService.upload(room,owner.getId(),key,first))
                .isInstanceOf(BusinessException.class);
        verify(broker,times(1)).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
        var revised = chat.deleteText(room,result.id(),owner.getId());
        assertThat(revised.additionalPhotos()).hasSize(1);
        assertThat(revised.contentDeletedAt()).isNotNull();
        var removed = chat.deletePhoto(room,result.id(),owner.getId());
        assertThat(removed.revision()).isEqualTo(2);
        assertThat(removed.additionalPhotos()).isEmpty();
        mvc.perform(auth(get(extra),peer)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from chat_album_photos where message_id=?",Long.class,result.id())).isZero();
        assertThatThrownBy(() -> photoService.album(room,owner.getId(),key,files,"안녕하세요"))
                .isInstanceOf(BusinessException.class);
    }

    @Test void aFailedAlbumRollsBackEveryPartAndTheSameKeyCanBeRetried() throws Exception {
        var room = direct();
        var key = UUID.randomUUID();
        var image = image(23,17,Color.RED);
        var files = List.<org.springframework.web.multipart.MultipartFile>of(image,image,image);
        var before = messages.count();
        var covers = photos.count();
        var extras = jdbc.queryForObject("select count(*) from chat_album_photos",Long.class);
        assertThatThrownBy(() -> photoService.album(room,outsider.getId(),key,files,null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> photoService.album(room,owner.getId(),key,Collections.nCopies(6,image),null))
                .isInstanceOf(BusinessException.class);
        var invalid = new MockMultipartFile("images","bad.png","image/png",new byte[]{1});
        assertThatThrownBy(() -> photoService.album(room,owner.getId(),key,List.of(image,invalid),null))
                .isInstanceOf(BusinessException.class);
        var large = new MockMultipartFile("images","big.png","image/png",new byte[3*1024*1024]);
        assertThatThrownBy(() -> photoService.album(room,owner.getId(),key,List.of(large,large),null))
                .isInstanceOf(BusinessException.class);
        jdbc.execute("alter table chat_album_photos add constraint fail_last_image check (position_no <> 3)");
        try {
            assertThatThrownBy(() -> photoService.album(room,owner.getId(),key,files,null))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        } finally { jdbc.execute("alter table chat_album_photos drop constraint fail_last_image"); }
        assertThat(messages.count()).isEqualTo(before);
        assertThat(photos.count()).isEqualTo(covers);
        assertThat(jdbc.queryForObject("select count(*) from chat_album_photos",Long.class)).isEqualTo(extras);
        verify(broker,never()).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
        var ids=concurrent(i -> photoService.album(room,owner.getId(),key,files,null).id());
        assertThat(new HashSet<>(ids)).hasSize(1);
        verify(broker,times(1)).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
        assertThat(history.sync(room,peer.getId(),0,10).content().getFirst().additionalPhotos()).hasSize(2);
    }

    @Test void photosAreAtomicDeduplicatedPrivateAndDeletedRetriesCannotRestoreThem() throws Exception {
        Long room=direct();var key=UUID.randomUUID();var file=image(20,10,Color.RED);
        var a=photoService.upload(room,owner.getId(),key,file);var b=photoService.upload(room,owner.getId(),key,file);
        assertThat(a.id()).isEqualTo(b.id());assertThat(a.photo().width()).isEqualTo(20);
        mvc.perform(auth(get(a.photo().url()),peer)).andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(auth(delete(a.photo().url()),peer)).andExpect(status().isForbidden());
        var deleted=chat.deletePhoto(room,a.id(),owner.getId());assertThat(deleted.revision()).isEqualTo(1);assertThat(deleted.photo().url()).isNull();
        assertThat(chat.deletePhoto(room,a.id(),owner.getId()).revision()).isEqualTo(1);
        mvc.perform(auth(get(a.photo().url()),peer)).andExpect(status().isNotFound());
        assertThatThrownBy(()->photoService.upload(room,owner.getId(),key,file)).isInstanceOf(BusinessException.class);
        var lookup=history.lookup(room,peer.getId(),List.of(a.id())).getFirst();assertThat(lookup.photo().deletedAt()).isNotNull();assertThat(lookup.revision()).isEqualTo(1);
        verify(broker,times(2)).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
        assertThat(jdbc.queryForObject("select image_bytes from chat_message_photos where message_id=?",byte[].class,a.id())).isNull();
    }
    @Test void photoStoreFailureRollsBackMessageAndAllowsRetryWithSameKey() throws Exception {
        Long room=direct();var key=UUID.randomUUID();var file=image(23,17,Color.MAGENTA);
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(images.prepare(file,2048).bytes()));
        long before=messages.count();jdbc.execute("alter table chat_message_photos add constraint fail_chat_photo check (image_hash <> '"+hash+"')");
        try {
            mvc.perform(multipart("/api/chat/rooms/"+room+"/photos").file(file).param("requestId",key.toString()).header("Authorization",token(owner)))
                    .andExpect(status().isInternalServerError());
        } finally {jdbc.execute("alter table chat_message_photos drop constraint fail_chat_photo");}
        assertThat(messages.count()).isEqualTo(before);assertThat(rooms.getRoom(room,peer.getId()).lastMessageId()).isZero();
        verify(broker,never()).convertAndSend(eq("/topic/chat."+room),any(ChatMessageResponseDto.class));
        assertThat(photoService.upload(room,owner.getId(),key,file).photo()).isNotNull();
    }
    @Test void invalidInputsPageBoundsAndSameKeyDifferentMessageKindAreRejected() throws Exception {
        Long room=direct();var key=UUID.randomUUID();text(room,owner,"정상");
        send(room,owner,UUID.randomUUID()," ").andExpect(status().isBadRequest());
        send(room,owner,UUID.randomUUID(),"x".repeat(4001)).andExpect(status().isBadRequest());
        chat.sendMessage(room,owner.getId(),new ChatMessageRequestDto(null,"문자",key));
        mvc.perform(multipart("/api/chat/rooms/"+room+"/photos").file(image(20,10,Color.BLACK)).param("requestId",key.toString()).header("Authorization",token(owner)))
                .andExpect(status().isConflict());
        mvc.perform(auth(get("/api/chat/rooms/my/page").param("size","101"),owner)).andExpect(status().isBadRequest());
        mvc.perform(auth(get("/api/chat/rooms/"+room+"/messages/sync").param("afterId","-1"),owner)).andExpect(status().isBadRequest());
        mvc.perform(auth(get("/api/chat/rooms/my/page"),outsider)).andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(multipart("/api/chat/rooms/"+room+"/photos").file(new MockMultipartFile("image","bad.png","image/png",new byte[]{1,2}))
                .param("requestId",UUID.randomUUID().toString()).header("Authorization",token(owner))).andExpect(status().isBadRequest());
    }
    @Test void swaggerPublishesSecuritySchemasAndPhotoJsonErrors() throws Exception {
        String api = mvc.perform(get("/v3/api-docs/haazy")
                        .header("Authorization", ApiDocumentationAuth.adminBearer(users, jwt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/chat/rooms/{id}/messages/sync'].get.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/api/chat/rooms/{id}/messages/{messageId}/photo'].get.responses['403'].content['application/json'].schema['$ref']").value("#/components/schemas/ErrorResponse"))
                .andExpect(jsonPath("$.paths['/api/chat/rooms/{id}/photos'].post.requestBody.content['multipart/form-data'].schema['$ref']").value("#/components/schemas/ChatPhotoUploadRequest"))
                .andExpect(jsonPath("$.components.schemas.ChatMessageResponseDto.properties.senderId").exists())
                .andReturn().getResponse().getContentAsString();
        Files.createDirectories(Path.of("build/api-docs"));Files.writeString(Path.of("build/api-docs/haazy-chat-sync.json"),api);
    }
    User user(String prefix) {return users.saveAndFlush(User.builder().email(prefix+UUID.randomUUID()+"@dgsw.hs.kr")
            .password("unused").name("비공개 실명").nickname(prefix+"별명").grade(UserGrade.BRONZE).build());}
    Long direct() {return rooms.direct(owner.getId(),peer.getId()).id();}
    ChatMessageResponseDto text(Long room,User sender,String content) {return chat.sendMessage(room,sender.getId(),new ChatMessageRequestDto("spoofed",content,UUID.randomUUID()));}
    String token(User user) {return "Bearer "+jwt.createAccessToken(user);}
    MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request,User user) {return request.header("Authorization",token(user)).contentType(MediaType.APPLICATION_JSON);}
    ResultActions send(Long room,User sender,UUID key,String content) throws Exception {return mvc.perform(auth(post("/api/chat/rooms/"+room+"/messages"),sender)
            .content("{\"username\":\"victim@example.com\",\"requestId\":\""+key+"\",\"content\":\""+content+"\"}"));}
    MockMultipartFile image(int width,int height,Color color) throws Exception {
        var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(color);g.fillRect(0,0,width,height);g.dispose();
        var output=new ByteArrayOutputStream();ImageIO.write(image,"PNG",output);image.flush();return new MockMultipartFile("image","photo.png","image/png",output.toByteArray());
    }
    <T>List<T> concurrent(IntFunction<T> operation) throws Exception {
        var start=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(4)) {
            var calls=java.util.stream.IntStream.range(0,4).mapToObj(i->pool.submit(()->{start.await(5,TimeUnit.SECONDS);return operation.apply(i);})).toList();
            start.countDown();var result=new ArrayList<T>();for(var call:calls)result.add(call.get(15,TimeUnit.SECONDS));return result;
        }
    }
    TransactionTemplate transaction() {var t=new TransactionTemplate(transactionManager);t.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);return t;}
}
