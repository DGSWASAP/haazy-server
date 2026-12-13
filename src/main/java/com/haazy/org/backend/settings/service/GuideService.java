package com.haazy.org.backend.settings.service;

import com.haazy.org.backend.settings.dto.SettingsDto.*;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class GuideService {
  private final Guide terms, privacy, notices;

  @Value("${app.info.terms-version:}")
  private String termsVersion;

  public GuideService(
      @Value("${app.info.terms-url:}") String terms,
      @Value("${app.info.privacy-url:}") String privacy,
      @Value("${app.info.notices-url:}") String notices) {
    this.terms = guide(terms);
    this.privacy = guide(privacy);
    this.notices = guide(notices);
  }

  public PublicGuides publicGuides() {
    return new PublicGuides(terms, privacy, "CONFIGURED".equals(terms.status()) && termsVersion != null
        && termsVersion.matches("[A-Za-z0-9._-]{1,64}") ? termsVersion : null);
  }

  public MemberGuides memberGuides() {
    return new MemberGuides(notices);
  }

  private Guide guide(String value) {
    if (value == null || value.isBlank()) return new Guide("UNCONFIGURED", null);
    try {
      URI uri = URI.create(value.strip());
      if (!"https".equalsIgnoreCase(uri.getScheme())
          || uri.getHost() == null
          || uri.getUserInfo() != null) return new Guide("INVALID_CONFIGURATION", null);
      return new Guide("CONFIGURED", uri.toASCIIString());
    } catch (IllegalArgumentException ex) {
      return new Guide("INVALID_CONFIGURATION", null);
    }
  }
}
