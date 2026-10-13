package com.haazy.org.backend.lost.repository;

import com.haazy.org.backend.category.entity.Category;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface LostCategoryRepository extends Repository<Category, Long> {

    boolean existsByIdAndTypeIgnoreCase(Long id, String type);

    @Query(value = "SELECT id, name FROM categories WHERE UPPER(type) = 'LOST' ORDER BY id", nativeQuery = true)
    List<LostCategoryView> findAllLostCategories();

    interface LostCategoryView {
        Long getId();

        String getName();
    }
}
