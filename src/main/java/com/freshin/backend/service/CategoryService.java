package com.freshin.backend.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.CategoryRequestDTO;
import com.freshin.backend.dto.responseDTO.CategoryResponseDTO;
import com.freshin.backend.dto.responseDTO.SubcategoryResponseDTO;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Subcategory;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.SubcategoryRepository;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final SubcategoryRepository subcategoryRepository;
    private final ProductRepository productRepository;
    private final SubcategoryService subcategoryService;
    private final EntityManager entityManager;
    private final TransactionTemplate requiresNewReadTxTemplate;

    public CategoryService(
            CategoryRepository categoryRepository,
            SubcategoryRepository subcategoryRepository,
            ProductRepository productRepository,
            SubcategoryService subcategoryService,
            EntityManager entityManager,
            TransactionTemplate transactionTemplate) {
        this.categoryRepository = categoryRepository;
        this.subcategoryRepository = subcategoryRepository;
        this.productRepository = productRepository;
        this.subcategoryService = subcategoryService;
        this.entityManager = entityManager;
        this.requiresNewReadTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.requiresNewReadTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTxTemplate.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public List<CategoryResponseDTO> getActiveCategories() {
        return categoryRepository.findByEnabledTrueOrderByNameAsc()
                .stream()
                .map(category -> toCategoryResponseDTO(category, true))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CategoryResponseDTO> getAllCategories() {
        return categoryRepository.findAllByOrderByNameAsc()
                .stream()
                .map(category -> toCategoryResponseDTO(category, false))
                .toList();
    }

    @Transactional(readOnly = true)
    public CategoryResponseDTO getPublicCategoryById(Long id) {
        Category category = findCategoryEntityById(id);
        if (!Boolean.TRUE.equals(category.getEnabled())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found");
        }
        return toCategoryResponseDTO(category, true);
    }

    @Transactional(readOnly = true)
    public CategoryResponseDTO getCategoryById(Long id) {
        return toCategoryResponseDTO(findCategoryEntityById(id), false);
    }

    @Transactional
    public CategoryResponseDTO createCategory(CategoryRequestDTO request) {
        String normalizedName = request.getName().trim();
        if (categoryRepository.existsByNameIgnoreCase(normalizedName)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category already exists: " + normalizedName);
        }

        Category category = new Category();
        applyCategoryFields(category, request, normalizedName);
        Category saved = categoryRepository.save(category);

        if (request.getSubcategories() != null) {
            syncSubcategories(saved, request.getSubcategories());
        }

        return toCategoryResponseDTO(saved, false);
    }

    @Transactional
    public CategoryResponseDTO updateCategory(Long id, CategoryRequestDTO request) {
        Category category = lockFreshCategory(id);
        String normalizedName = request.getName().trim();
        if (categoryRepository.existsByNameIgnoreCaseAndIdNot(normalizedName, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category already exists: " + normalizedName);
        }

        applyCategoryFields(category, request, normalizedName);
        Category saved = categoryRepository.save(category);

        if (request.getSubcategories() != null) {
            syncSubcategories(saved, request.getSubcategories());
        }

        return toCategoryResponseDTO(saved, false);
    }

    @Transactional
    public void deleteCategory(Long id) {
        Category category = lockFreshCategory(id);
        List<Long> subcategoryIds = subcategoryRepository.findIdsByCategoryIdOrderByIdAsc(id);
        List<Subcategory> lockedSubcategories = lockSubcategoriesInOrder(subcategoryIds);

        boolean hasProductsSameTx = productRepository.existsByCategoryId(id)
                || (!subcategoryIds.isEmpty() && productRepository.existsBySubcategoryIdIn(subcategoryIds));
        Boolean hasProductsCommitted = requiresNewReadTxTemplate.execute(status ->
                productRepository.existsByCategoryId(id)
                        || (!subcategoryIds.isEmpty() && productRepository.existsBySubcategoryIdIn(subcategoryIds)));
        if (hasProductsSameTx || Boolean.TRUE.equals(hasProductsCommitted)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete category with existing products; disable it instead");
        }

        if (!lockedSubcategories.isEmpty()) {
            subcategoryRepository.deleteAll(lockedSubcategories);
            subcategoryRepository.flush();
        }
        categoryRepository.delete(category);
        categoryRepository.flush();
    }

    public Category findCategoryEntityById(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
    }

    public CategoryResponseDTO toCategoryResponseDTO(Category category, boolean activeSubcategoriesOnly) {
        CategoryResponseDTO dto = new CategoryResponseDTO();
        dto.setId(category.getId());
        dto.setName(category.getName());
        dto.setGroupName(category.getGroupName());
        dto.setDescription(category.getDescription());
        dto.setImageUrl(category.getImageUrl());
        dto.setEnabled(category.getEnabled());
        dto.setProductCount(productRepository.countByCategoryIdAndActiveTrue(category.getId()));

        List<Subcategory> subcategories = activeSubcategoriesOnly
                ? subcategoryRepository.findByCategoryIdAndEnabledTrueOrderByNameAsc(category.getId())
                : subcategoryRepository.findByCategoryIdOrderByNameAsc(category.getId());
        List<SubcategoryResponseDTO> subcategoryDTOs = subcategories.stream()
                .map(subcategoryService::toSubcategoryResponseDTO)
                .toList();
        dto.setSubcategories(subcategoryDTOs);
        dto.setCreatedAt(category.getCreatedAt());
        dto.setUpdatedAt(category.getUpdatedAt());
        return dto;
    }

    private void applyCategoryFields(Category category, CategoryRequestDTO request, String normalizedName) {
        category.setName(normalizedName);
        category.setGroupName(hasText(request.getGroupName()) ? request.getGroupName().trim() : normalizedName);
        category.setDescription(trimOrNull(request.getDescription()));
        category.setImageUrl(trimOrNull(request.getImageUrl()));
        category.setEnabled(request.getEnabled() != null ? request.getEnabled() : Boolean.TRUE);
    }

    private void syncSubcategories(Category category, List<String> requestedNames) {
        Map<String, String> normalizedRequested = new LinkedHashMap<>();
        for (String rawName : requestedNames) {
            if (rawName != null && !rawName.trim().isEmpty()) {
                String trimmed = rawName.trim();
                normalizedRequested.putIfAbsent(trimmed.toLowerCase(), trimmed);
            }
        }

        List<Long> existingIds = subcategoryRepository.findIdsByCategoryIdOrderByIdAsc(category.getId());
        List<Subcategory> existing = lockSubcategoriesInOrder(existingIds);
        Map<String, Subcategory> existingByLower = new LinkedHashMap<>();
        List<Subcategory> toDelete = new ArrayList<>();
        for (Subcategory sub : existing) {
            String lowerName = sub.getName().trim().toLowerCase();
            existingByLower.put(lowerName, sub);
            if (!normalizedRequested.containsKey(lowerName)) {
                toDelete.add(sub);
            }
        }

        if (!toDelete.isEmpty()) {
            List<Long> deleteIds = toDelete.stream().map(Subcategory::getId).toList();
            boolean hasSameTx = productRepository.existsBySubcategoryIdIn(deleteIds);
            Boolean hasCommitted = requiresNewReadTxTemplate.execute(
                    status -> productRepository.existsBySubcategoryIdIn(deleteIds));
            if (hasSameTx || Boolean.TRUE.equals(hasCommitted)) {
                for (Subcategory sub : toDelete) {
                    boolean subSameTx = productRepository.existsBySubcategoryId(sub.getId());
                    Boolean subCommitted = requiresNewReadTxTemplate.execute(
                            status -> productRepository.existsBySubcategoryId(sub.getId()));
                    if (subSameTx || Boolean.TRUE.equals(subCommitted)) {
                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Cannot remove subcategory '" + sub.getName() + "' because products reference it");
                    }
                }
            }
            subcategoryRepository.deleteAll(toDelete);
            subcategoryRepository.flush();
        }

        for (Map.Entry<String, String> entry : normalizedRequested.entrySet()) {
            Subcategory match = existingByLower.get(entry.getKey());
            if (match == null) {
                Subcategory created = new Subcategory();
                created.setCategory(category);
                created.setName(entry.getValue());
                created.setEnabled(Boolean.TRUE);
                subcategoryRepository.save(created);
            } else if (!match.getName().equals(entry.getValue())) {
                match.setName(entry.getValue());
                subcategoryRepository.save(match);
            }
        }
    }

    private Category lockFreshCategory(Long id) {
        Category category = categoryRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
        entityManager.detach(category);
        return categoryRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
    }

    private List<Subcategory> lockSubcategoriesInOrder(List<Long> subcategoryIds) {
        if (subcategoryIds == null || subcategoryIds.isEmpty()) {
            return List.of();
        }
        List<Subcategory> locked = new ArrayList<>(subcategoryIds.size());
        for (Long subId : subcategoryIds) {
            Subcategory sub = subcategoryRepository.findByIdForUpdate(subId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));
            entityManager.detach(sub);
            Subcategory refreshed = subcategoryRepository.findByIdForUpdate(subId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));
            locked.add(refreshed);
        }
        return locked;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
