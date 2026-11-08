package com.haazy.org.backend.lost.entity;

public enum LostItemStatus {
    SEARCHING,
    KEEPING,
    MATCHED,
    COMPLETED,
    CLOSED;

    public static LostItemStatus initialFor(LostItemType type) {
        return type == LostItemType.FOUND ? KEEPING : SEARCHING;
    }

    public String labelFor(LostItemType type) {
        return switch (this) {
            case SEARCHING -> "찾는 중";
            case KEEPING -> "보관 중";
            case MATCHED -> "전달 협의 중";
            case COMPLETED -> type == LostItemType.FOUND ? "반환 완료" : "찾았어요";
            case CLOSED -> "종료";
        };
    }
}
