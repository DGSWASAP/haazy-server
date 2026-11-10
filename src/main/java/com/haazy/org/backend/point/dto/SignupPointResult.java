package com.haazy.org.backend.point.dto;

public record SignupPointResult(long awardedPoints, Status status) {
    public enum Status { PAID, ALREADY_PAID, HISTORY_UNKNOWN }
}
