package com.haazy.org.backend.ai.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.ai.service.OpenRouterPhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftAiClient;
import com.haazy.org.backend.ai.service.PhotoDraftClient;
import org.junit.jupiter.api.Test;

class AiConfigurationTest {

    private final PhotoDraftClient google = mock(PhotoDraftClient.class);
    private final PhotoDraftClient router = mock(PhotoDraftClient.class);

    @Test
    void modeZeroSelectsGoogleWithoutCallingEitherProvider() {
        assertThat(AiConfiguration.selectClient(0, google, router)).isSameAs(google);

        verifyNoInteractions(google, router);
    }

    @Test
    void modeOneSelectsOpenRouterWithoutCallingEitherProvider() {
        assertThat(AiConfiguration.selectClient(1, google, router)).isSameAs(router);

        verifyNoInteractions(google, router);
    }

    @Test
    void unsupportedModeFailsInsteadOfSilentlyChoosingAProvider() {
        for (int mode : new int[] {-1, 2}) {
            assertThatThrownBy(() -> AiConfiguration.selectClient(mode, google, router))
                    .isInstanceOf(IllegalStateException.class);
        }

        verifyNoInteractions(google, router);
    }

    @Test
    void activeClientFactoryFollowsConfiguredMode() {
        var googleClient = mock(PhotoDraftAiClient.class);
        var routerClient = mock(OpenRouterPhotoDraftAiClient.class);

        assertThat(AiConfiguration.MODE).isIn(0, 1);
        PhotoDraftClient expected = AiConfiguration.MODE == 0 ? googleClient : routerClient;
        assertThat(new AiConfiguration().activePhotoDraftAiClient(googleClient, routerClient))
                .isSameAs(expected);

        verifyNoInteractions(googleClient, routerClient);
    }

    @Test
    void unconfiguredSelectedProviderDoesNotFallBackToConfiguredInactiveProvider() {
        when(google.isConfigured()).thenReturn(false);
        when(router.isConfigured()).thenReturn(true);

        PhotoDraftClient selected = AiConfiguration.selectClient(0, google, router);

        assertThat(selected).isSameAs(google);
        assertThat(selected.isConfigured()).isFalse();
        verify(google).isConfigured();
        verifyNoInteractions(router);
    }
}
