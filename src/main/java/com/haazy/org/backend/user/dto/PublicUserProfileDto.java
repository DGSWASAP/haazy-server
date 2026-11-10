package com.haazy.org.backend.user.dto;

import com.haazy.org.backend.errand.entity.Errand;
import com.haazy.org.backend.errand.dto.ErrandPhotoDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;

public final class PublicUserProfileDto {
    private PublicUserProfileDto() {}

    @Schema(name = "PublicUserProfileResponse", description = "로그인 회원에게 공개하는 프로필. 실명·이메일·연락처·인증정보는 포함하지 않습니다.")
    public record Response(
            Long id,
            String nickname,
            String grade,
            @Schema(allowableValues = {"default", "star", "heart", "clover"}) String avatarId,
            @Schema(description = "자기소개. 없으면 빈 문자열", maxLength = 500) String introduction,
            @Schema(description = "해당 회원의 전체 포인트 거래 합계") long pointBalance,
            @Schema(description = "해당 회원이 수행자인 COMPLETED 심부름 수") long completedErrandCount,
            @Schema(description = "현재 존재하는 해당 회원의 커뮤니티 글 수. 다른 종류의 글과 댓글 제외") long communityPostCount,
            RecruitingErrands recruitingErrands) {}

    @Schema(name = "PublicProfileRecruitingErrands", description = "작성한 MATCHING 상태의 심부름만 조회. 최신 작성 시각·ID 내림차순")
    public record RecruitingErrands(
            List<RecruitingErrand> content,
            @Schema(description = "0부터 시작하는 페이지") int page,
            int size,
            long totalElements,
            int totalPages,
            boolean hasNext) {
        public static RecruitingErrands from(Page<Errand> page, Map<Long, List<ErrandPhotoDto.Response>> photos) {
            return new RecruitingErrands(page.getContent().stream()
                    .map(errand -> RecruitingErrand.from(errand, photos.getOrDefault(errand.getId(), List.of()))).toList(),
                    page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages(), page.hasNext());
        }
    }

    @Schema(name = "PublicProfileRecruitingErrand")
    public record RecruitingErrand(
            Long id,
            Long categoryId,
            String title,
            String content,
            @Schema(description = "보상 포인트(P). 기존 심부름의 price와 같은 값") Integer price,
            @Schema(allowableValues = "MATCHING") String status,
            LocalDateTime createdAt,
            @Schema(description = "활성 심부름 사진. 없으면 빈 배열") List<ErrandPhotoDto.Response> photos) {
        public static RecruitingErrand from(Errand errand, List<ErrandPhotoDto.Response> photos) {
            return new RecruitingErrand(errand.getId(), errand.getCategoryId(), errand.getTitle(),
                    errand.getContent(), errand.getPrice(), errand.getStatus(), errand.getCreatedAt(), List.copyOf(photos));
        }
    }
}
