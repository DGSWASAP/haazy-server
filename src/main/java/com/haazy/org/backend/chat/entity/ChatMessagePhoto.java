package com.haazy.org.backend.chat.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity @Table(name="chat_message_photos")
@Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class ChatMessagePhoto {
    @Id @Column(name="message_id") private Long messageId;
    @OneToOne(fetch=FetchType.LAZY,optional=false) @MapsId
    @JoinColumn(name="message_id") @OnDelete(action=OnDeleteAction.CASCADE) private ChatMessage message;
    @Column(name="image_hash",nullable=false,length=64,updatable=false) private String imageHash;
    @Column(name="image_bytes",columnDefinition="LONGBLOB") private byte[] imageBytes;
    @Column(name="byte_size",nullable=false,updatable=false) private int byteSize;
    @Column(nullable=false,updatable=false) private int width;
    @Column(nullable=false,updatable=false) private int height;
    @Column(name="deleted_at") private LocalDateTime deletedAt;

    public ChatMessagePhoto(ChatMessage message,String hash,byte[] bytes,int width,int height) {
        this.message=message;this.imageHash=hash;this.imageBytes=bytes;
        this.byteSize=bytes.length;this.width=width;this.height=height;
    }
    public void remove(LocalDateTime now) {if(deletedAt==null){deletedAt=now;imageBytes=null;}}
}
