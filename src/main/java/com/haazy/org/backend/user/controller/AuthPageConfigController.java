package com.haazy.org.backend.user.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthPageConfigController {
    private final String clientId;

    public AuthPageConfigController(@Value("${google.client-id:}") String clientId) {
        this.clientId = clientId.trim();
    }

    @GetMapping("/auth/user/google-config")
    public ResponseEntity<GoogleConfig> googleConfig() {
        // OAuth client IDs are public identifiers; never expose a client secret here.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new GoogleConfig(clientId));
    }

    public record GoogleConfig(String clientId) {}
}
