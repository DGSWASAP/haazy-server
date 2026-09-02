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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth/admin")
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserService adminUserService;

    @PostMapping("/add")
    public ResponseEntity<Response> create(@Valid @RequestBody CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminUserService.create(request));
    }

    @GetMapping("/search/{userId}")
    public ResponseEntity<Response> getByUserId(@PathVariable String userId) {
        return ResponseEntity.ok(adminUserService.getByUserId(userId));
    }

    @PutMapping("revise/{userId}")
    public ResponseEntity<Response> update(
            @PathVariable String userId,
            @Valid @RequestBody UpdateRequest request
    ) {
        return ResponseEntity.ok(adminUserService.update(userId, request));
    }

    @DeleteMapping("delete/{userId}")
    public ResponseEntity<Void> delete(
            @PathVariable String userId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        adminUserService.delete(userId, principal.userId());
        return ResponseEntity.noContent().build();
    }
}
