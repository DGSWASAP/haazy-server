package com.haazy.org.backend.lost.repository;

import com.haazy.org.backend.category.entity.Category;
import java.util.List;
import org.springframework.data.repository.Repository;

public interface LostCategoryRepository extends Repository<Category, Long> {

    boolean existsByIdAndTypeIgnoreCase(Long id, String type);

    List<LostCategoryView> findAllByTypeIgnoreCaseOrderByIdAsc(String type);

    interface LostCategoryView {
        Long getId();

        String getName();
    }
}
