package com.haazy.org.backend.chat.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;

public final class ChatSyncDto {
    private ChatSyncDto() {}
    public record DirectRequest(@NotNull @Positive Long recipientId) {}
    public record ReadRequest(@NotNull @Positive Long lastReadMessageId) {}
    public record ReadReceipt(Long chatRoomId,Long readerId,long lastReadMessageId,LocalDateTime readAt) {}
    public record Messages(List<ChatMessageResponseDto> content,long nextCursor,boolean hasMore,long lastMessageId) {}
    public record RoomPage(List<ChatRoomDto.Response> content,int page,int size,long totalElements,int totalPages,boolean hasNext) {
        public static RoomPage of(Page<Long> page,List<ChatRoomDto.Response> content) {
            return new RoomPage(content,page.getNumber(),page.getSize(),page.getTotalElements(),page.getTotalPages(),page.hasNext());
        }
    }
    public record Member(Long id,String nickname,String avatarId,boolean available,long lastReadMessageId) {}
    public record Photo(
            @Schema(description="Bearer 인증 후 조회하는 상대 경로. 삭제됐으면 null") String url,
            String contentType,int byteSize,int width,int height,LocalDateTime deletedAt) {}
    @Schema(name="ChatPhotoUploadRequest",requiredProperties={"requestId","image"})
    public record PhotoUpload(UUID requestId,@Schema(type="string",format="binary") String image) {}
    public record DeliveryError(String code,String message,Long chatRoomId,UUID requestId) {}
}
