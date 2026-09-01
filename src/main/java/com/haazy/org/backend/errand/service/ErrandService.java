package com.haazy.org.backend.errand.service;

import com.haazy.org.backend.errand.dto.ErrandDto;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandRepository;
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