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
}
