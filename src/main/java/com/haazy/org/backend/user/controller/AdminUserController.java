package com.haazy.org.backend.user.controller;

import com.haazy.org.backend.user.dto.AdminUserDto.CreateRequest;
import com.haazy.org.backend.user.dto.AdminUserDto.Response;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.user.security.JwtPrincipal;
import com.haazy.org.backend.user.service.AdminUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserService adminUserService;

    @PostMapping
    public ResponseEntity<Response> create(@Valid @RequestBody CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminUserService.create(request));
    }

    @PutMapping("/{userId}")
    public ResponseEntity<Response> update(
            @PathVariable Long userId,
            @Valid @RequestBody UpdateRequest request
    ) {
        return ResponseEntity.ok(adminUserService.update(userId, request));
    }

    @DeleteMapping("/{loginId}")
    public ResponseEntity<Void> delete(
            @PathVariable String loginId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        adminUserService.delete(loginId, principal.loginId());
        return ResponseEntity.noContent().build();
    }
}
