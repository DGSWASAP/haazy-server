package com.haazy.org.backend.lost.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.haazy.org.backend.lost.repository.LostCategoryRepository.LostCategoryView;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.sql.init.mode=never"
})
class LostCategoryRepositoryTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private LostCategoryRepository lostCategoryRepository;

    @Test
    void readsNamesOfLostCategoriesInIdOrder() {
        jdbcTemplate.update("INSERT INTO categories (id, name, type) VALUES (?, ?, ?)",
                902L, "가방", "lost");
        jdbcTemplate.update("INSERT INTO categories (id, name, type) VALUES (?, ?, ?)",
                901L, "전자기기", "LOST");
        jdbcTemplate.update("INSERT INTO categories (id, name, type) VALUES (?, ?, ?)",
                903L, "자유게시판", "COMMUNITY");

        List<LostCategoryView> categories =
                lostCategoryRepository.findAllByTypeIgnoreCaseOrderByIdAsc("LOST");

        assertThat(categories).extracting(LostCategoryView::getId).containsExactly(901L, 902L);
        assertThat(categories).extracting(LostCategoryView::getName)
                .containsExactly("전자기기", "가방");
        assertThat(lostCategoryRepository.existsByIdAndTypeIgnoreCase(902L, "LOST"))
                .isTrue();
    }
}
