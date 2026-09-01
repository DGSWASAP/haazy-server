package com.haazy.org.backend.errand.controller;

import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.dto.ErrandListResponseDto;
import com.haazy.org.backend.errand.service.ErrandService;
import com.haazy.org.backend.user.security.JwtPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/errands")
@RequiredArgsConstructor
public class ErrandController {

    private final ErrandService errandService;

    @PostMapping
    public ResponseEntity<Long> createErrand(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ErrandDto dto
    ) {
        Long errandId = errandService.createErrand(principal.id(), dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(errandId);
    }

    @GetMapping
    public ResponseEntity<Page<ErrandListResponseDto>> getErrands(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(errandService.getErrands(keyword, categoryId, page, size));
    }

    @GetMapping("/me")
    public ResponseEntity<Page<ErrandListResponseDto>> getMyErrands(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(errandService.getMyErrands(principal.id(), page, size));
    }

    @GetMapping("/{errandId}")
    public ResponseEntity<ErrandListResponseDto> getErrand(@PathVariable Long errandId) {
        return ResponseEntity.ok(errandService.getErrand(errandId));
    }

    @PatchMapping("/{errandId}")
    public ResponseEntity<Void> updateErrand(
            @PathVariable Long errandId,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ErrandDto dto
    ) {
        errandService.updateErrand(errandId, principal.id(), dto);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{errandId}")
    public ResponseEntity<Void> deleteErrand(
            @PathVariable Long errandId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        errandService.deleteErrand(errandId, principal.id());
        return ResponseEntity.noContent().build();
    }
}
