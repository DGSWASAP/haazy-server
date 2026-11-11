package com.haazy.org.backend.chat;

import static org.assertj.core.api.Assertions.*;
import com.haazy.org.backend.chat.dto.ChatMessageRequestDto;
import com.haazy.org.backend.chat.service.*;
import com.haazy.org.backend.security.JwtProvider;
import com.haazy.org.backend.user.entity.*;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.*;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.socket.*;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"spring.datasource.url=jdbc:h2:mem:chat-socket-sync;MODE=MariaDB;DB_CLOSE_DELAY=-1","chat.rate-limit.send-per-second=0.001"})
class ChatSocketSyncIntegrationTest {
    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired JwtProvider jwt;
    @Autowired ChatRoomService rooms;
    @Autowired ChatService chat;
    @Autowired ChatMessageService history;
    final JsonMapper json=new JsonMapper();

    @Test void realSocketUsesAuthenticatedIdAcksRetriesAndKeepsErrorsPrivate() throws Exception {
        var a=user();var b=user();Long room=rooms.direct(a.getId(),b.getId()).id();UUID key=UUID.randomUUID();
        try(var first=new Client(a);var second=new Client(b)) {
            first.subscribe("acks","/user/queue/chat.acks");first.subscribe("errors","/user/queue/chat.errors");
            second.subscribe("messages","/topic/chat."+room);second.subscribe("errors","/user/queue/chat.errors");
            String body="{\"username\":\""+b.getEmail()+"\",\"content\":\"실시간\",\"requestId\":\""+key+"\"}";
            first.send("SEND\ndestination:/app/chat."+room+"\ncontent-type:application/json\n\n"+body+"\0");
            var ack=json.readTree(first.await("subscription:acks"));
            var delivered=json.readTree(second.await("subscription:messages"));
            assertThat(ack.get("senderId").longValue()).isEqualTo(a.getId());
            assertThat(delivered.get("id").longValue()).isEqualTo(ack.get("id").longValue());
            first.send("SEND\ndestination:/app/chat."+room+"\ncontent-type:application/json\n\n"+body+"\0");
            var retry=json.readTree(first.await("subscription:acks"));assertThat(retry.get("id").longValue()).isEqualTo(ack.get("id").longValue());
            assertThat(second.poll("subscription:messages",250)).isNull();
            first.send("SEND\ndestination:/app/chat."+room+"\ncontent-type:application/json\n\n{\"content\":\" \"}\0");
            var error=json.readTree(first.await("subscription:errors"));assertThat(error.get("code").stringValue()).isEqualTo("CHAT_MESSAGE_CONTENT_REQUIRED");
            assertThat(second.poll("subscription:errors",250)).isNull();
        }
    }
    @Test void realReconnectRecoversOfflineMessagesAndReceiptAppearsAfterReadCommit() throws Exception {
        var a=user();var b=user();Long room=rooms.direct(a.getId(),b.getId()).id();
        long cursor=history.sync(room,b.getId(),0,50).nextCursor();
        try(var online=new Client(b)) {online.subscribe("messages","/topic/chat."+room);}
        var offline=chat.sendMessage(room,a.getId(),new ChatMessageRequestDto(null,"오프라인 메시지",UUID.randomUUID()));
        try(var online=new Client(b);var sender=new Client(a)) {
            online.subscribe("messages","/topic/chat."+room);sender.subscribe("reads","/topic/chat."+room+".reads");
            var recovered=history.sync(room,b.getId(),cursor,50);assertThat(recovered.content()).extracting(m->m.id()).containsExactly(offline.id());
            // A private ack on the same socket confirms that preceding subscriptions were processed.
            sender.subscribe("acks","/user/queue/chat.acks");
            sender.send("SEND\ndestination:/app/chat."+room+"\ncontent-type:application/json\n\n{\"content\":\"연결 확인\",\"requestId\":\""+UUID.randomUUID()+"\"}\0");
            sender.await("subscription:acks");
            chat.markRead(room,b.getId(),offline.id());
            var receipt=json.readTree(sender.await("subscription:reads"));assertThat(receipt.get("readerId").longValue()).isEqualTo(b.getId());
            assertThat(receipt.get("lastReadMessageId").longValue()).isEqualTo(offline.id());
        }
    }
    @Test void restAndSocketShareTheSameUserSendBucket() throws Exception {
        var a=user();var b=user();Long room=rooms.direct(a.getId(),b.getId()).id();String access=jwt.createAccessToken(a);
        String body="{\"content\":\"재전송\",\"requestId\":\""+UUID.randomUUID()+"\"}";
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/chat/rooms/"+room+"/messages"))
                .header("Authorization","Bearer "+access).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try(var socket=new Client(a);var http=HttpClient.newHttpClient()) {
            socket.subscribe("acks","/user/queue/chat.acks");
            for(int i=0;i<10;i++)assertThat(http.send(request,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            var rejected=http.send(request,HttpResponse.BodyHandlers.ofString());
            assertThat(rejected.statusCode()).isEqualTo(429);assertThat(rejected.body()).contains("CHAT_RATE_LIMITED");
            socket.send("SEND\ndestination:/app/chat."+room+"\ncontent-type:application/json\n\n"+body+"\0");
            if(socket.poll("ERROR",1000)==null)assertThat(socket.closed.get(5,TimeUnit.SECONDS)).isNotNull();
        }
        assertThat(history.sync(room,b.getId(),0,50).content()).hasSize(1);
    }
    User user() {return users.saveAndFlush(User.builder().email(UUID.randomUUID()+"@dgsw.hs.kr").password("unused").name("Tester").nickname("별명").grade(UserGrade.BRONZE).build());}
    class Client implements AutoCloseable {
        final BlockingQueue<String> incoming=new LinkedBlockingQueue<>();
        final List<String> deferred=new ArrayList<>();
        final CompletableFuture<CloseStatus> closed=new CompletableFuture<>();
        final WebSocketSession socket;
        Client(User user) throws Exception {
            var handler=new TextWebSocketHandler() {
                final StringBuilder buffer=new StringBuilder();
                @Override public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                    session.sendMessage(new TextMessage("CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer "+jwt.createAccessToken(user)+"\n\n\0"));
                }
                @Override protected void handleTextMessage(WebSocketSession session,TextMessage message) {
                    buffer.append(message.getPayload());int end;
                    while((end=buffer.indexOf("\0"))>=0) {incoming.add(buffer.substring(0,end).stripLeading());buffer.delete(0,end+1);}
                }
                @Override public void afterConnectionClosed(WebSocketSession session,CloseStatus status) {closed.complete(status);}
            };
            socket=new StandardWebSocketClient().execute(handler,"ws://localhost:"+port+"/ws").get(5,TimeUnit.SECONDS);
            assertThat(poll("CONNECTED",5000)).isNotNull();
        }
        void send(String frame) throws Exception {socket.sendMessage(new TextMessage(frame));}
        void subscribe(String id,String destination) throws Exception {send("SUBSCRIBE\nid:"+id+"\ndestination:"+destination+"\nack:auto\n\n\0");}
        String await(String match) throws Exception {String value=poll(match,5000);assertThat(value).as("STOMP frame %s",match).isNotNull();return value.substring(value.indexOf("\n\n")+2);}
        String poll(String match,long ms) throws Exception {
            for(var iterator=deferred.iterator();iterator.hasNext();) {String s=iterator.next();if(matches(s,match)){iterator.remove();return s;}}
            long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(ms);
            while(System.nanoTime()<deadline) {
                var frame=incoming.poll(Math.max(1,TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime())),TimeUnit.MILLISECONDS);
                if(frame==null)return null;
                if(matches(frame,match))return frame;deferred.add(frame);
            }
            return null;
        }
        boolean matches(String frame,String match) {return frame.startsWith(match+"\n") || frame.contains("\n"+match+"\n");}
        @Override public void close() throws Exception {if(socket.isOpen())socket.close();}
    }
}
