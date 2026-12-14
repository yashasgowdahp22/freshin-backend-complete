
package com.freshin.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.Subcategory;

import jakarta.persistence.LockModeType;

public interface SubcategoryRepository extends JpaRepository<Subcategory, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Subcategory s WHERE s.id = :id")
    Optional<Subcategory> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT s.category.id FROM Subcategory s WHERE s.id = :id")
    Optional<Long> findCategoryIdById(@Param("id") Long id);

    @Query("SELECT s.id FROM Subcategory s WHERE s.category.id = :categoryId ORDER BY s.id ASC")
    List<Long> findIdsByCategoryIdOrderByIdAsc(@Param("categoryId") Long categoryId);

    List<Subcategory> findByCategoryIdOrderByNameAsc(Long categoryId);

    List<Subcategory> findByCategoryIdAndEnabledTrueOrderByNameAsc(Long categoryId);

    Optional<Subcategory> findByCategoryIdAndNameIgnoreCase(Long categoryId, String name);

    boolean existsByCategoryIdAndNameIgnoreCase(Long categoryId, String name);

    boolean existsByCategoryIdAndNameIgnoreCaseAndIdNot(Long categoryId, String name, Long id);
}
