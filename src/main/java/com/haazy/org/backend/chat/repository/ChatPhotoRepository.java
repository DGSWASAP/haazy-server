package com.haazy.org.backend.chat.repository;

import com.haazy.org.backend.chat.entity.ChatMessagePhoto;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatPhotoRepository extends JpaRepository<ChatMessagePhoto,Long> {
    @Query("select p.messageId as messageId,p.byteSize as byteSize,p.width as width,p.height as height,p.deletedAt as deletedAt from ChatMessagePhoto p where p.messageId in :ids")
    List<Metadata> metadata(@Param("ids")Collection<Long> ids);
    interface Metadata {Long getMessageId();int getByteSize();int getWidth();int getHeight();LocalDateTime getDeletedAt();}
}
