package com.haazy.org.backend.settings;

import static org.assertj.core.api.Assertions.assertThat;

import com.haazy.org.backend.settings.service.GuideService;
import org.junit.jupiter.api.Test;

class GuideServiceTest {
  @Test
  void missingLinksAreExplicitlyUnconfigured() {
    var service = new GuideService("", "  ", "");
    assertThat(service.publicGuides().terms().status()).isEqualTo("UNCONFIGURED");
    assertThat(service.publicGuides().terms().url()).isNull();
    assertThat(service.publicGuides().privacy().url()).isNull();
    assertThat(service.memberGuides().notices().status()).isEqualTo("UNCONFIGURED");
  }

  @Test
  void configuredUrlsMayContainDocumentAnchors() {
    var guide =
        new GuideService("https://school.example.test/privacy#collection", "", "")
            .publicGuides()
            .terms();
    assertThat(guide.status()).isEqualTo("CONFIGURED");
    assertThat(guide.url()).isEqualTo("https://school.example.test/privacy#collection");
  }

  @Test
  void invalidLinksAreNeverExposedAsConfigured() {
    for (String invalid :
        new String[] {
          "javascript:alert(1)",
          "not a url",
          "http://school.example.test/terms",
          "https://user:password@school.example.test"
        }) {
      var guide = new GuideService(invalid, "", "").publicGuides().terms();
      assertThat(guide.status()).isEqualTo("INVALID_CONFIGURATION");
      assertThat(guide.url()).isNull();
    }
  }
}
