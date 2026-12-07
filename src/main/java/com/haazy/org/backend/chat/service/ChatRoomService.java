package com.haazy.org.backend.chat.service;

import com.haazy.org.backend.block.service.BlockService;
import com.haazy.org.backend.chat.dto.*;
import com.haazy.org.backend.chat.entity.ChatRoom;
import com.haazy.org.backend.chat.entity.ChatRoom.Kind;
import com.haazy.org.backend.chat.repository.*;
import com.haazy.org.backend.errand.repository.ErrandRepository;
import com.haazy.org.backend.lost.entity.LostItemStatus;
import com.haazy.org.backend.lost.repository.LostItemRepository;
import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.user.service.EmailNormalizer;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service @RequiredArgsConstructor @Transactional(isolation=Isolation.READ_COMMITTED)
public class ChatRoomService {
    static final int MAX_PARTICIPANTS=20;
    private final ChatRoomRepository rooms;
    private final ChatMessageRepository messages;
    private final UserRepository users;
    private final ErrandRepository errands;
    private final LostItemRepository lostItems;
    private final ChatAccess access;
    private final ChatViews views;
    private final BlockService blocks;

    public ChatRoomDto.Response createRoom(ChatRoomDto.CreateRequest request,String callerEmail) {
        return createRoom(request, byEmail(callerEmail).getId());
    }

    public ChatRoomDto.Response createRoom(ChatRoomDto.CreateRequest request, Long callerId) {
        User caller = users.findById(callerId).filter(user -> !user.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if(request.name()==null || request.name().isBlank())throw new BusinessException(ErrorCode.CHAT_ROOM_NAME_REQUIRED);
        if(request.name().strip().length()>100 || !ChatRoomDto.NAME_PATTERN.matcher(request.name().strip()).matches())throw invalid();
        Set<String> emails=new HashSet<>();emails.add(caller.getEmail());
        if(request.participants()!=null)for(String email:request.participants()) {
            if(email==null || email.isBlank() || email.length()>254)throw invalid();
            emails.add(EmailNormalizer.normalize(email));
        }
        if(emails.size()>MAX_PARTICIPANTS || emails.size()<2)throw invalid();
        Set<Long> ids = new HashSet<>();
        ids.add(callerId);
        for (String email : emails) {
            if (!email.equals(caller.getEmail())) {
                ids.add(byEmail(email).getId());
            }
        }
        if (ids.size() == 2) {
            Long peer = ids.stream().filter(id -> !id.equals(callerId)).findFirst().orElseThrow();
            return direct(callerId, peer, Kind.DIRECT, null, request.name().strip());
        }
        var people = lockActiveParticipants(ids);
        if (people.size() != ids.size()) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        var room = save(request.name().strip(), List.copyOf(people.values()), callerId, Kind.GROUP, null, null);
        return views.room(room, callerId);
    }
    @Transactional(readOnly = true)
    public List<ChatRoomDto.Candidate> searchPeople(Long caller, String name) {
        if (name.strip().isEmpty()) throw invalid();
        return users.searchChatUsers(caller, name.strip(), PageRequest.of(0, 20)).stream()
                .map(user -> new ChatRoomDto.Candidate(user.getId(), user.getNickname(), user.getAvatarId()))
                .toList();
    }

    public ChatRoomDto.Response createRoomByIds(ChatRoomDto.CreateByIdsRequest request, Long caller) {
        var ids = new HashSet<>(request.participantIds());
        if (!ids.add(caller)) throw invalid();
        if (ids.size() == 2) {
            Long peer = request.participantIds().iterator().next();
            return direct(caller, peer, Kind.DIRECT, null, request.name().strip());
        }
        var people = lockActiveParticipants(ids);
        if (people.size() != ids.size()) throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        for (Long peer : request.participantIds()) blocks.requireAllowed(caller, peer);
        return views.room(save(request.name().strip(), List.copyOf(people.values()), caller, Kind.GROUP, null, null), caller);
    }

    static boolean canInvite(ChatRoom room, Long caller) {
        return room.getKind() == Kind.GROUP &&
                (Objects.equals(room.getCreatorUserId(), caller) ||
                 (room.getCreatorUserId() == null && room.getCreatorEmail() == null));
    }

    public ChatRoomDto.Response direct(Long caller,Long recipient) {return direct(caller,recipient,Kind.DIRECT,null,"1:1 대화");}

    public ChatRoomDto.Response errandInquiry(Long id,Long caller) {
        var post=errands.findByIdForUpdate(id).orElseThrow(()->new BusinessException(ErrorCode.ERRAND_NOT_FOUND));
        var key=directKey(caller,post.getRequesterId(),Kind.ERRAND,id);
        if (!post.isMatching() && !rooms.existsByDirectKey(key)) throw new BusinessException(ErrorCode.CHAT_INQUIRY_NOT_AVAILABLE);
        return direct(caller,post.getRequesterId(),Kind.ERRAND,id,inquiryName(post.getTitle()));
    }
    public ChatRoomDto.Response lostInquiry(Long id,Long caller) {
        var post=lostItems.findByIdForUpdate(id).orElseThrow(()->new BusinessException(ErrorCode.LOST_ITEM_NOT_FOUND));
        var key=directKey(caller,post.getAuthorId(),Kind.LOST_ITEM,id);
        if (post.getStatus() != LostItemStatus.SEARCHING && post.getStatus() != LostItemStatus.KEEPING
                && !rooms.existsByDirectKey(key))
            throw new BusinessException(ErrorCode.CHAT_INQUIRY_NOT_AVAILABLE);
        return direct(caller,post.getAuthorId(),Kind.LOST_ITEM,id,inquiryName(post.getTitle()));
    }
    private ChatRoomDto.Response direct(Long caller,Long recipient,Kind kind,Long contextId,String name) {
        String key=directKey(caller,recipient,kind,contextId);
        var people = lockActiveParticipants(Set.of(caller, recipient));
        if (people.size() != 2) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        blocks.requireAllowed(caller, recipient);
        var existing=rooms.lockByDirectKey(key);
        if (existing.isPresent()) {
            var room = existing.get();
            if (!room.getMembers().containsKey(caller)) {
                room.addMember(caller, people.get(caller).getEmail(), LocalDateTime.now().truncatedTo(ChronoUnit.MICROS),
                        messages.lastId(room.getId()));
            }
            return views.room(room, caller);
        }
        if(kind==Kind.DIRECT) {
            var old=rooms.findLegacyDirect(caller,recipient,Kind.DIRECT,PageRequest.of(0,1));
            if(!old.isEmpty()) {old.getFirst().adoptDirectKey(key);return views.room(old.getFirst(),caller);}
        }
        return views.room(save(name,List.copyOf(people.values()),caller,kind,contextId,key),caller);
    }
    private String directKey(Long caller,Long recipient,Kind kind,Long contextId) {
        if(caller==null || recipient==null || caller<1 || recipient<1)throw invalid();
        if(caller.equals(recipient))throw new BusinessException(ErrorCode.FORBIDDEN);
        return kind.name().toLowerCase(Locale.ROOT)+":"+(contextId==null?"":contextId+":")+Math.min(caller,recipient)+":"+Math.max(caller,recipient);
    }
    private ChatRoom save(String name,List<User> people,Long creator,Kind kind,Long context,String key) {
        var email=people.stream().filter(u->u.getId().equals(creator)).findFirst().orElseThrow().getEmail();
        var room=ChatRoom.builder().name(name).participants(people.stream().map(User::getEmail).collect(Collectors.toSet()))
                .createdAt(LocalDateTime.now().truncatedTo(ChronoUnit.MICROS)).creatorEmail(email).build();
        room.initialize(creator,kind,context,key,people.stream().map(User::getId).collect(Collectors.toSet()));
        return rooms.saveAndFlush(room);
    }
    public void leave(Long id, Long caller) {
        var user = users.findByIdForUpdate(caller).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        var room = rooms.findByIdForUpdate(id).orElse(null);
        if (room == null || !room.getMembers().containsKey(caller)) return;
        room.removeMember(caller, user.getEmail());
        if (room.getKind() == Kind.GROUP && Objects.equals(room.getCreatorUserId(), caller)) {
            var successor = users.findAllById(room.getMembers().keySet()).stream()
                    .filter(member -> !member.isWithdrawn())
                    .min(Comparator.comparing((User member) -> room.getMembers().get(member.getId()).getJoinedAt())
                            .thenComparing(User::getId));
            successor.ifPresent(member -> room.transferCreator(member.getId(), member.getEmail()));
        }
    }

    @Transactional(readOnly=true)
    public ChatRoomDto.Response getRoom(Long id,Long caller) {var room=access.room(id);access.member(room,caller);return views.room(room,caller);}
    @Transactional(readOnly=true)
    public ChatRoomDto.Response getRoom(Long id,String email) {return getRoom(id,byEmail(email).getId());}
    @Transactional(readOnly=true)
    public List<ChatRoomDto.Response> getMyRooms(String email) {return getMyRooms(byEmail(email).getId());}
    @Transactional(readOnly=true)
    public List<ChatRoomDto.Response> getMyRooms(Long caller) {return load(rooms.idsForMember(caller),caller);}
    @Transactional(readOnly=true)
    public ChatSyncDto.RoomPage page(Long caller,int page,int size) {
        if(page<0 || size<1 || size>100)throw invalid();
        var ids=rooms.pageForMember(caller,PageRequest.of(page,size));return ChatSyncDto.RoomPage.of(ids,load(ids.getContent(),caller));
    }
    private List<ChatRoomDto.Response> load(List<Long> ids,Long caller) {
        if(ids.isEmpty())return List.of();
        var loaded=rooms.loadMembers(ids).stream().collect(Collectors.toMap(ChatRoom::getId,Function.identity()));
        return views.rooms(ids.stream().map(loaded::get).filter(Objects::nonNull)
                .filter(room -> room.getMembers().containsKey(caller)).toList(), caller);
    }
    public ChatRoomDto.Response addParticipant(Long id,String username,String callerEmail) {
        return addParticipant(id, username, byEmail(callerEmail).getId());
    }

    public ChatRoomDto.Response addParticipant(Long id, String username, Long caller) {
        boolean validUsername = username != null && !username.isBlank() && username.length() <= 254;
        Long invitedId = validUsername
                ? users.findByEmail(EmailNormalizer.normalize(username)).map(User::getId).orElse(null)
                : null;
        Set<Long> ids = new HashSet<>();
        ids.add(caller);
        if (invitedId != null) {
            ids.add(invitedId);
        }
        // Resolve identities without exposing invitee existence before the room authorization.
        var people = lockActiveParticipants(ids);
        User inviter = people.get(caller);
        if (inviter == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        var room = access.locked(id);
        access.member(room, caller);
        if(room.getKind()==Kind.ERRAND || room.getKind()==Kind.LOST_ITEM)throw new BusinessException(ErrorCode.FORBIDDEN);
        // 1:1 대화를 상대 동의 없이 제3자에게 공개하지 않는다. 여러 명이 대화하려면 새 그룹방을 만든다.
        if(room.getKind()==Kind.DIRECT)throw new BusinessException(ErrorCode.CHAT_DIRECT_INVITE_NOT_ALLOWED);
        boolean legacy=room.getCreatorUserId()==null && room.getCreatorEmail()==null;
        if(!legacy && !Objects.equals(caller,room.getCreatorUserId()))throw new BusinessException(ErrorCode.FORBIDDEN);
        if (!validUsername) {
            throw invalid();
        }
        var invited = people.get(invitedId);
        if (invited == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        if(!room.getMembers().containsKey(invited.getId())) {
            if(room.getMembers().size()>=MAX_PARTICIPANTS)throw invalid();
            room.addMember(invited.getId(),invited.getEmail(),LocalDateTime.now().truncatedTo(ChronoUnit.MICROS),messages.lastId(id));
            // 기존 방은 실제로 참여자를 추가한 첫 초대자만 생성자가 된다. 이미 참여 중인 회원을 다시 초대해도 권한을 가져가지 않는다.
            if(legacy)room.claimCreatorIfAbsent(caller,inviter.getEmail());
        }
        return views.room(room,caller);
    }

    private Map<Long, User> lockActiveParticipants(Set<Long> ids) {
        Map<Long, User> people = new LinkedHashMap<>();
        for (Long id : new TreeSet<>(ids)) {
            users.findByIdForUpdate(id).ifPresent(user -> people.put(id, user));
        }
        return people;
    }

    private User byEmail(String email) {return users.findByEmail(EmailNormalizer.normalize(email)).orElseThrow(()->new BusinessException(ErrorCode.USER_NOT_FOUND));}
    private String inquiryName(String title) {
        String name=title==null?"":title.strip();
        return name.length()<=100 && ChatRoomDto.NAME_PATTERN.matcher(name).matches()?name:"게시글 문의";
    }
    private BusinessException invalid() {return new BusinessException(ErrorCode.VALIDATION_FAILED);}
}
