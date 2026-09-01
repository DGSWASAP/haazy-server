package com.haazy.backend.errand.service;

import com.haazy.backend.errand.dto.ErrandDto;
import com.haazy.backend.errand.entity.Errand;
import com.haazy.backend.errand.repository.ErrandRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ErrandService {

    private final ErrandRepository errandRepository;

    @Transactional
    public Long createErrand(ErrandDto dto) {

        Errand errand = new Errand(
                dto.getRequesterId(),
                dto.getCategoryId(),
                dto.getTitle(),
                dto.getContent(),
                dto.getPrice()
        );

        Errand savedErrand = errandRepository.save(errand);

        return savedErrand.getId();
    }
}