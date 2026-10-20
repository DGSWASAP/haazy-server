package com.haazy.org.backend.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.haazy.org.backend.exception.ErrorCode;
import java.text.Normalizer;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.ObjectMapper;

class PhotoDraftContentTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest(name = "{0}")
    @MethodSource("koreanDrafts")
    void acceptsKoreanDraftsIncludingBrandsAndDecomposedHangul(
            String description, String title, String content) {
        String json = mapper.writeValueAsString(Map.of("title", title, "content", content));

        var draft = PhotoDraftContent.parse(mapper, json);

        assertThat(Normalizer.normalize(draft.title(), Normalizer.Form.NFC))
                .isEqualTo(Normalizer.normalize(title, Normalizer.Form.NFC));
        assertThat(Normalizer.normalize(draft.content(), Normalizer.Form.NFC))
                .isEqualTo(Normalizer.normalize(content, Normalizer.Form.NFC));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nonKoreanDrafts")
    void rejectsNonKoreanTitleOrContentWithoutReturningProviderText(
            String description, String title, String content) {
        String json = mapper.writeValueAsString(Map.of("title", title, "content", content));

        assertThatThrownBy(() -> PhotoDraftContent.parse(mapper, json))
                .isInstanceOfSatisfying(PhotoDraftContent.NonKoreanDraftException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AI_INVALID_RESPONSE);
                    assertThat(error.getMessage()).isEqualTo(ErrorCode.AI_INVALID_RESPONSE.getMessage());
                    assertThat(error.getCause()).isNull();
                });
    }

    private static Stream<Arguments> koreanDrafts() {
        return Stream.of(
                Arguments.of("일반 한국어",
                        "검은 지갑을 찾습니다", "도서관에서 검은 지갑을 잃어버렸습니다. 찾으신 분은 알려주세요."),
                Arguments.of("라틴 문자 브랜드·숫자·이모지 혼용",
                        "KitKat F1 포장지 소개 🏎️", "KitKat F1 디자인의 포장지입니다. Apple iPhone 17로 촬영했어요. 🍫"),
                Arguments.of("NFD로 분해된 한글",
                        Normalizer.normalize("빨간 포장지를 소개합니다", Normalizer.Form.NFD),
                        Normalizer.normalize("사진에 빨간 포장지가 보입니다. 제품 이름을 확인해주세요.", Normalizer.Form.NFD)));
    }

    private static Stream<Arguments> nonKoreanDrafts() {
        return Stream.of(
                Arguments.of("실제 오류 사례의 한국어·중국어 혼합 본문",
                        "KitKat F1 포장지 소개",
                        "손에 든 킷Kat 포장지 안 구겨진 F1 자동차 모양의 키트가 보입니다. "
                                + "빨간 포장에 공식 F1 파트너 표기가 되어 있어大约의 제품이 업데이트로 보입니다. "
                                + "사진을 찍어두면 간식과 콘셉트 디자인을 한눈에 볼 수 있어 좋아요."),
                Arguments.of("중국어 제목", "寻找黑色钱包", "검은 지갑을 찾고 있습니다."),
                Arguments.of("중국어 본문", "검은 지갑을 찾습니다", "我丢了一个黑色钱包，请联系我。"),
                Arguments.of("한국어 제목에 섞인 한자", "검은 지갑大约을 찾습니다", "검은 지갑을 찾고 있습니다."),
                Arguments.of("일본어 제목", "なくしたさいふ", "검은 지갑을 찾고 있습니다."),
                Arguments.of("일본어 본문", "검은 지갑을 찾습니다", "黒いさいふをなくしました。"),
                Arguments.of("한국어 제목에 섞인 히라가나", "지갑あ을 찾습니다", "검은 지갑을 찾고 있습니다."),
                Arguments.of("한국어 본문에 섞인 히라가나", "빨간 포장지 소개", "빨간 あ 포장지입니다."),
                Arguments.of("한국어 제목에 섞인 가타카나", "キットKat 포장지 소개", "빨간 포장지입니다."),
                Arguments.of("한국어 본문에 섞인 가타카나", "빨간 포장지 소개", "빨간 キットKat 포장지입니다."),
                Arguments.of("한글 없는 영문 제목", "KitKat F1", "빨간 포장지입니다."),
                Arguments.of("한글 없는 영문·숫자·이모지 본문", "빨간 포장지 소개", "KitKat F1 2026 🏎️"));
    }
}
