package com.freshin.backend.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.responseDTO.CategoryResponseDTO;
import com.freshin.backend.dto.responseDTO.SubcategoryResponseDTO;
import com.freshin.backend.service.CategoryService;
import com.freshin.backend.service.SubcategoryService;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService categoryService;
    private final SubcategoryService subcategoryService;

    public CategoryController(CategoryService categoryService, SubcategoryService subcategoryService) {
        this.categoryService = categoryService;
        this.subcategoryService = subcategoryService;
    }

    @GetMapping
    public ResponseEntity<List<CategoryResponseDTO>> getActiveCategories() {
        return ResponseEntity.ok(categoryService.getActiveCategories());
    }

    @GetMapping("/{id}")
    public ResponseEntity<CategoryResponseDTO> getCategoryById(@PathVariable Long id) {
        return ResponseEntity.ok(categoryService.getPublicCategoryById(id));
    }

    @GetMapping("/{id}/subcategories")
    public ResponseEntity<List<SubcategoryResponseDTO>> getActiveSubcategories(@PathVariable Long id) {
        return ResponseEntity.ok(subcategoryService.getSubcategoriesByCategory(id, true));
    }
}
