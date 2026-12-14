package com.freshin.backend.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import jakarta.persistence.EntityManager;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.SubcategoryRequestDTO;
import com.freshin.backend.dto.responseDTO.SubcategoryResponseDTO;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Subcategory;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.SubcategoryRepository;

@Service
public class SubcategoryService {

    private static final int MAX_PARENT_RACE_RETRY_ATTEMPTS = 5;

    private final SubcategoryRepository subcategoryRepository;
    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final EntityManager entityManager;
    private final TransactionTemplate writeTxTemplate;
    private final TransactionTemplate requiresNewReadTxTemplate;

    public SubcategoryService(
            SubcategoryRepository subcategoryRepository,
            CategoryRepository categoryRepository,
            ProductRepository productRepository,
            EntityManager entityManager,
            TransactionTemplate transactionTemplate) {
        this.subcategoryRepository = subcategoryRepository;
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
        this.entityManager = entityManager;
        this.writeTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.writeTxTemplate.setReadOnly(false);

        this.requiresNewReadTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.requiresNewReadTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTxTemplate.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public List<SubcategoryResponseDTO> getSubcategoriesByCategory(Long categoryId, boolean activeOnly) {
        if (activeOnly) {
            Category category = categoryRepository.findById(categoryId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
            if (!Boolean.TRUE.equals(category.getEnabled())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found");
            }
        } else if (!categoryRepository.existsById(categoryId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found");
        }
        List<Subcategory> subcategories = activeOnly
                ? subcategoryRepository.findByCategoryIdAndEnabledTrueOrderByNameAsc(categoryId)
                : subcategoryRepository.findByCategoryIdOrderByNameAsc(categoryId);
        return subcategories.stream()
                .map(this::toSubcategoryResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public SubcategoryResponseDTO getSubcategoryById(Long id) {
        return toSubcategoryResponseDTO(findSubcategoryEntityById(id));
    }

    @Transactional
    public SubcategoryResponseDTO createSubcategory(SubcategoryRequestDTO request) {
        Category category = lockFreshCategory(request.getCategoryId(), "Category not found");

        String normalizedName = request.getName().trim();
        if (subcategoryRepository.existsByCategoryIdAndNameIgnoreCase(category.getId(), normalizedName)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Subcategory already exists in category: " + normalizedName);
        }

        Subcategory subcategory = new Subcategory();
        subcategory.setCategory(category);
        applyRequest(subcategory, request, normalizedName);
        return toSubcategoryResponseDTO(subcategoryRepository.save(subcategory));
    }

    public SubcategoryResponseDTO updateSubcategory(Long id, SubcategoryRequestDTO request) {
        boolean outerTransactionActive = TransactionSynchronizationManager.isActualTransactionActive();
        for (int attempt = 1; ; attempt++) {
            try {
                return writeTxTemplate.execute(status -> executeUpdateSubcategoryInWriteTx(id, request));
            } catch (RetryableSubcategoryParentRaceException ex) {
                if (outerTransactionActive || attempt >= MAX_PARENT_RACE_RETRY_ATTEMPTS) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Subcategory parent category changed concurrently; please retry");
                }
            }
        }
    }

    public void deleteSubcategory(Long id) {
        boolean outerTransactionActive = TransactionSynchronizationManager.isActualTransactionActive();
        for (int attempt = 1; ; attempt++) {
            try {
                writeTxTemplate.executeWithoutResult(status -> executeDeleteSubcategoryInWriteTx(id));
                return;
            } catch (RetryableSubcategoryParentRaceException ex) {
                if (outerTransactionActive || attempt >= MAX_PARENT_RACE_RETRY_ATTEMPTS) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Subcategory parent category changed concurrently; please retry");
                }
            }
        }
    }

    private SubcategoryResponseDTO executeUpdateSubcategoryInWriteTx(Long id, SubcategoryRequestDTO request) {
        Long observedCategoryId = subcategoryRepository.findCategoryIdById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));

        List<Long> categoryIdsToLock = Stream.of(observedCategoryId, request.getCategoryId())
                .distinct()
                .sorted()
                .toList();
        Map<Long, Category> lockedCategories = new LinkedHashMap<>();
        for (Long catId : categoryIdsToLock) {
            String missingMessage = catId.equals(request.getCategoryId()) ? "Category not found" : "Subcategory not found";
            lockedCategories.put(catId, lockFreshCategory(catId, missingMessage));
        }

        Subcategory subcategory = lockFreshSubcategory(id);
        Long actualCategoryId = subcategory.getCategory() != null ? subcategory.getCategory().getId() : null;
        if (actualCategoryId == null || !actualCategoryId.equals(observedCategoryId)) {
            throw new RetryableSubcategoryParentRaceException();
        }

        Category targetCategory = lockedCategories.get(request.getCategoryId());
        if (!actualCategoryId.equals(targetCategory.getId()) && hasReferencingProducts(id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot move subcategory to another category while products reference it");
        }

        String normalizedName = request.getName().trim();
        if (subcategoryRepository.existsByCategoryIdAndNameIgnoreCaseAndIdNot(
                targetCategory.getId(), normalizedName, id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Subcategory already exists in category: " + normalizedName);
        }

        subcategory.setCategory(targetCategory);
        applyRequest(subcategory, request, normalizedName);
        return toSubcategoryResponseDTO(subcategoryRepository.saveAndFlush(subcategory));
    }

    private void executeDeleteSubcategoryInWriteTx(Long id) {
        Long observedCategoryId = subcategoryRepository.findCategoryIdById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));

        lockFreshCategory(observedCategoryId, "Subcategory not found");
        Subcategory subcategory = lockFreshSubcategory(id);
        Long actualCategoryId = subcategory.getCategory() != null ? subcategory.getCategory().getId() : null;
        if (actualCategoryId == null || !actualCategoryId.equals(observedCategoryId)) {
            throw new RetryableSubcategoryParentRaceException();
        }

        if (hasReferencingProducts(id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete subcategory with existing products");
        }
        subcategoryRepository.delete(subcategory);
        subcategoryRepository.flush();
    }

    private boolean hasReferencingProducts(Long subcategoryId) {
        boolean sameTxExists = productRepository.existsBySubcategoryId(subcategoryId);
        Boolean committedExists = requiresNewReadTxTemplate.execute(
                status -> productRepository.existsBySubcategoryId(subcategoryId));
        return sameTxExists || Boolean.TRUE.equals(committedExists);
    }

    private Category lockFreshCategory(Long categoryId, String missingMessage) {
        Category category = categoryRepository.findByIdForUpdate(categoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, missingMessage));
        entityManager.detach(category);
        return categoryRepository.findByIdForUpdate(categoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, missingMessage));
    }

    private Subcategory lockFreshSubcategory(Long id) {
        Subcategory subcategory = subcategoryRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));
        entityManager.detach(subcategory);
        return subcategoryRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));
    }

    private static final class RetryableSubcategoryParentRaceException extends RuntimeException {
    }

    public Subcategory findSubcategoryEntityById(Long id) {
        return subcategoryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));
    }

    public SubcategoryResponseDTO toSubcategoryResponseDTO(Subcategory subcategory) {
        SubcategoryResponseDTO dto = new SubcategoryResponseDTO();
        dto.setId(subcategory.getId());
        dto.setName(subcategory.getName());
        dto.setDescription(subcategory.getDescription());
        dto.setImageUrl(subcategory.getImageUrl());
        dto.setEnabled(subcategory.getEnabled());
        if (subcategory.getCategory() != null) {
            dto.setCategoryId(subcategory.getCategory().getId());
            dto.setCategoryName(subcategory.getCategory().getName());
        }
        dto.setCreatedAt(subcategory.getCreatedAt());
        dto.setUpdatedAt(subcategory.getUpdatedAt());
        return dto;
    }

    private void applyRequest(Subcategory subcategory, SubcategoryRequestDTO request, String normalizedName) {
        subcategory.setName(normalizedName);
        subcategory.setDescription(trimOrNull(request.getDescription()));
        subcategory.setImageUrl(trimOrNull(request.getImageUrl()));
        subcategory.setEnabled(request.getEnabled() != null ? request.getEnabled() : Boolean.TRUE);
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
