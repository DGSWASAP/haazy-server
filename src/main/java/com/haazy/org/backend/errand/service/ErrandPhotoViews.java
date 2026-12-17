package com.haazy.org.backend.errand.service;

import com.haazy.org.backend.errand.dto.ErrandListResponseDto;
import com.haazy.org.backend.errand.dto.ErrandPhotoDto.Response;
import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.repository.ErrandPhotoRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import com.haazy.org.backend.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ErrandPhotoViews {
    private final ErrandPhotoRepository photos;
    private final UserRepository users;

    public Map<Long, List<Response>> forErrands(Collection<Long> errandIds) {
        if (errandIds.isEmpty()) return Map.of();
        // One metadata-only query per page, including public-profile pages; never load image blobs here.
        return photos.findMetadataForErrands(errandIds).stream().collect(Collectors.groupingBy(
                ErrandPhotoRepository.Metadata::getErrandId,
                Collectors.mapping(Response::from, Collectors.toList())));
    }

    public Page<ErrandListResponseDto> attach(Page<Errand> errands) {
        var metadata = forErrands(errands.getContent().stream().map(Errand::getId).toList());
        var withdrawn = users.findWithdrawnIds(errands.stream().map(Errand::getRequesterId).distinct().toList());
        return errands.map(errand -> ErrandListResponseDto.from(errand,
                withdrawn.contains(errand.getRequesterId()), metadata.getOrDefault(errand.getId(), List.of())));
    }

    public ErrandListResponseDto attach(Errand errand) {
        return ErrandListResponseDto.from(errand, !users.findWithdrawnIds(List.of(errand.getRequesterId())).isEmpty(),
                forErrands(List.of(errand.getId())).getOrDefault(errand.getId(), List.of()));
    }
}
