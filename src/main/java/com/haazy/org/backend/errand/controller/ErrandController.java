package com.haazy.org.backend.errand.controller;

import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.service.ErrandService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/errands")
@RequiredArgsConstructor
public class ErrandController {

    private final ErrandService errandService;

    @PostMapping
    public ResponseEntity<Long> createErrand(
            @RequestBody ErrandDto dto
    ) {
        Long errandId = errandService.createErrand(dto);

        return ResponseEntity.ok(errandId);
    }
}