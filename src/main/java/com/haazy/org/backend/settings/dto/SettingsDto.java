package com.haazy.org.backend.settings.dto;

import com.haazy.org.backend.settings.entity.*;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.*;

public final class SettingsDto {
  private SettingsDto() {}

  public record InquiryRequest(
      @NotNull UUID requestId,
      @NotBlank @Size(max = 100) String title,
      @NotBlank @Size(max = 5000) String content) {}

  public record ProcessRequest(
      @NotNull SupportInquiry.Status status, @Size(max = 5000) String answer) {}

  public record Inquiry(
      Long id,
      String title,
      String content,
      SupportInquiry.Status status,
      String answer,
      LocalDateTime createdAt,
      LocalDateTime updatedAt) {
    public static Inquiry from(SupportInquiry i) {
      return new Inquiry(
          i.getId(),
          i.getTitle(),
          i.getContent(),
          i.getStatus(),
          i.getAnswer(),
          i.getCreatedAt(),
          i.getUpdatedAt());
    }
  }

  public record InquiryPage(
      List<Inquiry> content, int page, int size, long totalElements, int totalPages) {}

  public record PreferencePatch(Boolean pushEnabled, Boolean chatEnabled, Boolean errandEnabled, Boolean noticeEnabled) {
    public PreferencePatch(Boolean pushEnabled, Boolean chatEnabled, Boolean errandEnabled) {
      this(pushEnabled, chatEnabled, errandEnabled, null);
    }
  }

  public record Preferences(boolean pushEnabled, boolean chatEnabled, boolean errandEnabled, boolean noticeEnabled) {
    public static Preferences from(NotificationPreference p) {
      var switches = p.getSwitches();
      return new Preferences(
          switches.isEnabled(), switches.isChatEnabled(), switches.isErrandEnabled(), p.isNoticeEnabled());
    }
  }

  public record Guide(
      @Schema(description = "CONFIGURED, UNCONFIGURED, INVALID_CONFIGURATION") String status,
      @Schema(nullable = true, description = "미설정·유효하지 않은 설정이면 null") String url) {}

  public record PublicGuides(Guide terms, Guide privacy, String termsVersion) {}

  public record MemberGuides(Guide notices) {}
}
