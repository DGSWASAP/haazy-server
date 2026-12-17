package com.haazy.org.backend.chat.repository;

import com.haazy.org.backend.chat.entity.ChatAlbumPhoto;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ChatAlbumRepository extends JpaRepository<ChatAlbumPhoto, Long> {
    interface Metadata {
        Long getMessageId();
        int getPosition();
        int getByteSize();
        int getWidth();
        int getHeight();
    }

    @Query("""
        select a.message.id as messageId, a.position as position, a.byteSize as byteSize,
               a.width as width, a.height as height
        from ChatAlbumPhoto a where a.message.id in :ids order by a.message.id, a.position
        """)
    List<Metadata> metadata(Collection<Long> ids);

    @Query("select a.imageHash from ChatAlbumPhoto a where a.message.id = :id order by a.position")
    List<String> hashes(Long id);

    @Query("""
        select a.imageBytes from ChatAlbumPhoto a, ChatMessagePhoto cover
        where a.message.id = :id and a.position = :position and a.message.chatRoomId = :roomId
          and cover.messageId = a.message.id and cover.deletedAt is null
        """)
    Optional<byte[]> availableBytes(Long roomId, Long id, int position);

    @Modifying
    @Query("delete from ChatAlbumPhoto a where a.message.id = :id")
    void removeImages(Long id);
}
