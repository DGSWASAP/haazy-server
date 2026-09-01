package com.haazy.org.backend.errand.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class ErrandDto {

    private Long requesterId;

    private Long categoryId;

    private String title;

    private String content;

    private Integer price;
}