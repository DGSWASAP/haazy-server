package com.haazy.org.backend.chat.controller;

import com.haazy.org.backend.chat.dto.*;
import com.haazy.org.backend.chat.service.*;
import com.haazy.org.backend.chat.security.ChatSendLimiter;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.exception.ErrorResponse;
import com.haazy.org.backend.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.*;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.UUID;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController @RequestMapping(value="/api/chat/rooms",produces="application/json") @RequiredArgsConstructor
@Tag(name="채팅",description="문의·문자·읽음·재연결·사진. 모든 REST는 Bearer 인증 필요")
@SecurityRequirement(name="bearerAuth")
@ApiResponse(responseCode="400",description="필수값·UUID·페이지·이미지·문자 검증 실패",content=@Content(mediaType="application/json",schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="401",description="인증 필요",content=@Content(mediaType="application/json",schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="403",description="대화 권한 없음 또는 개인 메시지 제한(INTERACTION_BLOCKED)",content=@Content(mediaType="application/json",schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="404",description="회원·게시글·대화·볼 수 있는 메시지·사진 없음",content=@Content(mediaType="application/json",schema=@Schema(implementation=ErrorResponse.class)))
@ApiResponse(responseCode="409",description="같은 요청 ID 내용 충돌·삭제 사진 재전송 또는 신규 문의 불가",content=@Content(mediaType="application/json",schema=@Schema(implementation=ErrorResponse.class)))
public class ChatSyncController {
    private final ChatRoomService rooms;
    private final ChatMessageService history;
    private final ChatService chat;
    private final ChatPhotoService photos;
    private final ChatSendLimiter sendLimiter;
    @PostMapping("/direct")
    @Operation(summary="회원 ID로 일반 1:1 대화 열기",description="recipientId는 상대 숫자 회원 ID. 자기 자신은 불가. 양방향·동시 요청도 같은 방을 반환합니다. 게시글 문의방과는 구분합니다.")
    public ResponseEntity<ChatRoomDto.Response> direct(@AuthenticationPrincipal JwtPrincipal p,@Valid @org.springframework.web.bind.annotation.RequestBody ChatSyncDto.DirectRequest r) {return ok(rooms.direct(p.id(),r.recipientId()));}
    @PostMapping("/inquiries/errands/{id}")
    @Operation(summary="심부름 작성자와 문의방 열기",description="본문 없이 게시글 ID를 보냅니다. 상대는 서버가 작성자로 결정하고 자신 글에는 문의할 수 없습니다. 최초에는 MATCHING 상태만 가능하며 기존 동일 글·회원 쌍의 문의방은 재사용합니다. 선정·포인트 변경은 하지 않습니다.")
    public ResponseEntity<ChatRoomDto.Response> errand(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p) {return ok(rooms.errandInquiry(id,p.id()));}
    @PostMapping("/inquiries/lost-items/{id}")
    @Operation(summary="분실물 작성자와 문의방 열기",description="새 문의는 SEARCHING·KEEPING 상태만 가능하며 같은 글·회원 쌍의 방은 재사용합니다. 상대 회원 ID·이메일을 요청에서 받지 않습니다. 포인트 지급은 없습니다.")
    public ResponseEntity<ChatRoomDto.Response> lost(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p) {return ok(rooms.lostInquiry(id,p.id()));}
    @GetMapping("/my/page")
    @Operation(summary="내 대화방 페이지",description="page 0부터·기본 0, size 1~100·기본 20. 최신 메시지 ID·방 ID 내림차순. content/page/size/totalElements/totalPages/hasNext, 비었으면 content: []. 안 읽음 수는 해당 페이지의 메시지 수와 무관한 전체 집계입니다.")
    public ResponseEntity<ChatSyncDto.RoomPage> page(@AuthenticationPrincipal JwtPrincipal p,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {return ok(rooms.page(p.id(),page,size));}
    @GetMapping("/{id}/messages/sync")
    @Operation(summary="ID 커서로 메시지 동기화",description="afterId 기본 0, size 기본 50·최대 100. 볼 수 있는 메시지를 ID 오름차순으로 반환합니다. content/nextCursor/hasMore/lastMessageId, 빈 결과는 content: []와 기존 커서. 새 앱은 STOMP 구독 후 마지막 REST 커서부터 반복 조회하고 ID별 큰 revision으로 병합합니다. 조회는 읽음 처리가 아닙니다.")
    public ResponseEntity<ChatSyncDto.Messages> sync(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@RequestParam(defaultValue="0") @Min(0) long afterId,@RequestParam(defaultValue="50") @Min(1) @Max(100) int size) {return ok(history.sync(id,p.id(),afterId,size));}
    @GetMapping("/{id}/messages/lookup")
    @Operation(summary="이미 받은 메시지의 최신 상태 조회",description="ids는 1~100개 숫자 ID 목록입니다. 입력 순서대로 중복을 제거한 배열을 반환합니다. 재연결 시 캐시한 사진 메시지를 다시 조회해 삭제·revision을 반영합니다. 다른 방·초대 전·없는 ID가 있으면 전체 404입니다. 새 메시지는 /sync 커서로 가져옵니다.")
    public ResponseEntity<List<ChatMessageResponseDto>> lookup(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@RequestParam @Size(min=1,max=100) List<@Positive Long> ids) {return ok(history.lookup(id,p.id(),ids));}
    @PostMapping("/{id}/messages")
    @Operation(summary="REST 문자 메시지 전송",description="content는 공백 제외 필수·최대 1000자. requestId UUID를 새 메시지에 발급하고 재전송에는 재사용합니다. 같은 키·같은 내용은 기존 메시지, 다른 내용은 409입니다. 발신 ID는 JWT에서 가져오며 username은 무시합니다. DB 확정 뒤 /topic/chat.{id}로 전파하며 재전송은 새 메시지 이벤트를 만들지 않습니다.")
    @ApiResponse(responseCode="429",description="회원별 전송 속도 초과",content=@Content(mediaType="application/json",schema=@Schema(implementation=ErrorResponse.class)))
    public ResponseEntity<ChatMessageResponseDto> message(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@Valid @org.springframework.web.bind.annotation.RequestBody ChatMessageRequestDto r) {requireSendPermit(p.id());return ok(chat.sendMessage(id,p.id(),r));}
    @PutMapping("/{id}/read")
    @Operation(summary="읽음 위치 확정",description="lastReadMessageId는 본인이 볼 수 있는 해당 방 메시지 ID입니다. 최초/이후 더 큰 값만 반영하고 과거 값 재전송은 위치를 되돌리지 않습니다. 다른 방·미래·초대 전 ID는 거절합니다. 커밋 후 /topic/chat.{id}.reads에 readerId·읽음 위치를 전파합니다.")
    public ResponseEntity<ChatSyncDto.ReadReceipt> read(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@Valid @org.springframework.web.bind.annotation.RequestBody ChatSyncDto.ReadRequest r) {return ok(chat.markRead(id,p.id(),r.lastReadMessageId()));}
    @DeleteMapping("/{id}/messages/{messageId}/text")
    @Operation(summary="보낸 글 또는 사진 캡션 삭제", description="참여자가 자신이 보낸 글을 전송 후 20분까지 삭제합니다. 사진은 유지되며 재요청은 같은 결과를 반환합니다.")
    public ResponseEntity<ChatMessageResponseDto> deleteText(@PathVariable @Positive Long id,
            @PathVariable @Positive Long messageId, @AuthenticationPrincipal JwtPrincipal p) {
        return ok(chat.deleteText(id, messageId, p.id()));
    }

    @PostMapping(value="/{id}/albums", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary="사진과 글을 메시지 한 건으로 전송", description="images를 보낼 순서대로 1~5회 지정합니다. JPEG·PNG 합계 5MiB, 각 2천만 화소 이내. content는 선택이며 최대 1,000자입니다. 같은 UUID로 같은 사진 순서와 글을 재전송하면 기존 메시지를 반환합니다.")
    public ResponseEntity<ChatMessageResponseDto> album(@PathVariable @Positive Long id,
            @AuthenticationPrincipal JwtPrincipal p, @RequestParam UUID requestId,
            @RequestParam("images") List<MultipartFile> images, @RequestParam(required=false) String content,
            @RequestParam(required=false) String replyToMessageId) {
        requireSendPermit(p.id());
        return ok(photos.album(id, p.id(), requestId, images, content, replyToMessageId));
    }

    @GetMapping(value="/{id}/messages/{messageId}/photo/{position}", produces=MediaType.IMAGE_JPEG_VALUE)
    @Operation(summary="묶음의 추가 사진 조회", description="대표 사진은 기존 /photo로, 2~5번째 사진은 응답의 additionalPhotos 경로로 조회합니다.")
    public ResponseEntity<byte[]> albumPhoto(@PathVariable @Positive Long id, @PathVariable @Positive Long messageId,
            @PathVariable @Min(2) @Max(ChatPhotoService.ALBUM_LIMIT) int position, @AuthenticationPrincipal JwtPrincipal p) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff").body(chat.downloadAlbumPhoto(id, messageId, p.id(), position));
    }

    @PostMapping(value="/{id}/photos",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary="사진 한 장을 메시지로 전송",description="multipart requestId(UUID)·image 필수. JPEG/PNG 5MiB·2000만 화소 이하, 최대 변 2048px JPEG로 정제하며 EXIF/GPS를 제거합니다. 메시지와 사진을 함께 저장해 미연결 업로드가 남지 않습니다. 같은 키·같은 사진은 기존 메시지, 다른 사진·삭제 후 재전송은 409입니다.",requestBody=@io.swagger.v3.oas.annotations.parameters.RequestBody(content=@Content(mediaType="multipart/form-data",schema=@Schema(implementation=ChatSyncDto.PhotoUpload.class))))
    @ApiResponse(responseCode="413",description="사진/요청 용량 초과",content=@Content(mediaType="application/json",schema=@Schema(implementation=ErrorResponse.class)))
    @ApiResponse(responseCode="429",description="회원별 전송 속도 초과",content=@Content(mediaType="application/json",schema=@Schema(implementation=ErrorResponse.class)))
    public ResponseEntity<ChatMessageResponseDto> photo(@PathVariable @Positive Long id,@AuthenticationPrincipal JwtPrincipal p,@Parameter(hidden=true) @RequestParam UUID requestId,@Parameter(hidden=true) @RequestParam MultipartFile image) {requireSendPermit(p.id());return ok(photos.upload(id,p.id(),requestId,image));}
    @GetMapping(value="/{id}/messages/{messageId}/photo",produces=MediaType.IMAGE_JPEG_VALUE)
    @Operation(summary="볼 수 있는 대화 사진 조회",description="대화 참여자이며 초대 이후 볼 수 있는 메시지만 조회합니다. URL에 Bearer 헤더가 필요하고 삭제된 사진은 404입니다.")
    @ApiResponse(responseCode="200",description="정제된 JPEG 바이트",content=@Content(mediaType="image/jpeg",schema=@Schema(type="string",format="binary")))
    public ResponseEntity<byte[]> download(@PathVariable @Positive Long id,@PathVariable @Positive Long messageId,@AuthenticationPrincipal JwtPrincipal p) {return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").body(chat.downloadPhoto(id,messageId,p.id()));}
    @DeleteMapping("/{id}/messages/{messageId}/photo")
    @Operation(summary="본인이 보낸 사진 삭제",description="발신자만 전송 후 20분까지 사진 바이트를 삭제합니다. 묶음은 사진 전체를 삭제하고 캡션은 유지합니다. 메시지·재전송 키는 보존하고 revision을 한 번 올립니다. 반복 삭제는 같은 결과이며 과거 업로드 재시도로 사진이 복원되지 않습니다.")
    public ResponseEntity<ChatMessageResponseDto> delete(@PathVariable @Positive Long id,@PathVariable @Positive Long messageId,@AuthenticationPrincipal JwtPrincipal p) {return ok(chat.deletePhoto(id,messageId,p.id()));}
    private <T>ResponseEntity<T> ok(T body) {return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
    private void requireSendPermit(Long id) {if(!sendLimiter.tryAcquire(id))throw new BusinessException(ErrorCode.CHAT_RATE_LIMITED);}
}
