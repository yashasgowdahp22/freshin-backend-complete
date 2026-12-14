package com.freshin.backend.controller;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.SubcategoryRequestDTO;
import com.freshin.backend.dto.responseDTO.SubcategoryResponseDTO;
import com.freshin.backend.service.SubcategoryService;

@RestController
@RequestMapping("/api/admin/subcategories")
@PreAuthorize("hasRole('ADMIN')")
public class AdminSubcategoryController {

    private final SubcategoryService subcategoryService;

    public AdminSubcategoryController(SubcategoryService subcategoryService) {
        this.subcategoryService = subcategoryService;
    }

    @GetMapping("/{id}")
    public ResponseEntity<SubcategoryResponseDTO> getSubcategoryById(@PathVariable Long id) {
        return ResponseEntity.ok(subcategoryService.getSubcategoryById(id));
    }

    @PostMapping
    public ResponseEntity<SubcategoryResponseDTO> createSubcategory(
            @Valid @RequestBody SubcategoryRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(subcategoryService.createSubcategory(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<SubcategoryResponseDTO> updateSubcategory(
            @PathVariable Long id,
            @Valid @RequestBody SubcategoryRequestDTO request) {
        return ResponseEntity.ok(subcategoryService.updateSubcategory(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteSubcategory(@PathVariable Long id) {
        subcategoryService.deleteSubcategory(id);
        return ResponseEntity.noContent().build();
    }
}
