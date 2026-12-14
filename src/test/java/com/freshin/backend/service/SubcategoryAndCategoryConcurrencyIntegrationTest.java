package com.freshin.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.CategoryRequestDTO;
import com.freshin.backend.dto.requestDTO.ProductRequestDTO;
import com.freshin.backend.dto.requestDTO.SubcategoryRequestDTO;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Subcategory;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.SubcategoryRepository;

@SpringBootTest
@ActiveProfiles("test")
class SubcategoryAndCategoryConcurrencyIntegrationTest {

    @Autowired
    private CategoryService categoryService;
    @Autowired
    private SubcategoryService subcategoryService;
    @Autowired
    private ProductService productService;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private SubcategoryRepository subcategoryRepository;
    @Autowired
    private ProductRepository productRepository;

    @AfterEach
    void cleanup() {
        productRepository.deleteAll();
        subcategoryRepository.deleteAll();
        categoryRepository.deleteAll();
    }

    @Test
    void rejectedCategorySyncAndSubcategoryMoveLeaveCommittedStateUnchanged() {
        Category catOne = saveCategory("P2 Real Rollback Cat 1");
        Category catTwo = saveCategory("P2 Real Rollback Cat 2");
        Subcategory sub = saveSubcategory(catOne, "P2 Kept Subcategory");
        Product product = saveProduct("P2 Linked Product", catOne, sub);

        CategoryRequestDTO updateCatReq = categoryRequest("P2 Renamed Should Rollback", List.of("Replacement Sub"));
        assertThatThrownBy(() -> categoryService.updateCategory(catOne.getId(), updateCatReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        Category persistedCat = categoryRepository.findById(catOne.getId()).orElseThrow();
        Subcategory persistedSub = subcategoryRepository.findById(sub.getId()).orElseThrow();
        assertThat(persistedCat.getName()).isEqualTo("P2 Real Rollback Cat 1");
        assertThat(persistedSub.getCategory().getId()).isEqualTo(catOne.getId());
        assertThat(subcategoryRepository.findByCategoryIdOrderByNameAsc(catOne.getId()))
                .extracting(Subcategory::getName)
                .containsExactly("P2 Kept Subcategory");

        SubcategoryRequestDTO moveReq = subcategoryRequest("P2 Kept Subcategory", catTwo.getId());
        assertThatThrownBy(() -> subcategoryService.updateSubcategory(sub.getId(), moveReq))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        assertThat(subcategoryRepository.findById(sub.getId()).orElseThrow().getCategory().getId())
                .isEqualTo(catOne.getId());
        Product persistedProduct = productRepository.findById(product.getId()).orElseThrow();
        assertThat(persistedProduct.getCategory().getId()).isEqualTo(catOne.getId());
        assertThat(persistedProduct.getSubcategory().getId()).isEqualTo(sub.getId());
    }

    @Test
    void concurrentProductCreationAndSubcategoryReassignmentSerializeInBothLockOrders() throws Exception {
        for (int i = 0; i < 4; i++) {
            final int iteration = i;
            boolean reverseCategoryOrder = (iteration % 2 == 1);
            Category firstCreated = saveCategory("P2 Concurrent Cat A-" + iteration);
            Category secondCreated = saveCategory("P2 Concurrent Cat B-" + iteration);
            Category sourceCat = reverseCategoryOrder ? secondCreated : firstCreated;
            Category targetCat = reverseCategoryOrder ? firstCreated : secondCreated;
            Subcategory sub = saveSubcategory(sourceCat, "P2 Concurrent Sub-" + iteration);

            RaceOutcomes<Long, Long> outcomes = runConcurrentRace(
                    () -> productService.createProduct(productRequest("P2 Race Product-" + iteration, sourceCat.getId(), sub.getId())).getId(),
                    () -> subcategoryService.updateSubcategory(sub.getId(), subcategoryRequest(sub.getName(), targetCat.getId())).getCategoryId()
            );

            assertSingleWinner(outcomes, HttpStatus.BAD_REQUEST, HttpStatus.CONFLICT);

            Subcategory committedSub = subcategoryRepository.findById(sub.getId()).orElseThrow();
            List<Product> products = productRepository.findAll();
            if (outcomes.firstResult() != null) {
                assertThat(committedSub.getCategory().getId()).isEqualTo(sourceCat.getId());
                assertThat(products).hasSize(1);
                assertThat(products.get(0).getCategory().getId()).isEqualTo(sourceCat.getId());
                assertThat(products.get(0).getSubcategory().getId()).isEqualTo(sub.getId());
            } else {
                assertThat(committedSub.getCategory().getId()).isEqualTo(targetCat.getId());
                assertThat(products).isEmpty();
            }

            cleanup();
        }
    }

    @Test
    void concurrentProductUpdateAndSubcategoryReassignmentPreventMismatchedReferences() throws Exception {
        Category sourceCat = saveCategory("P2 Update Source Cat");
        Category targetCat = saveCategory("P2 Update Target Cat");
        Category initialProductCat = saveCategory("P2 Update Initial Cat");
        Subcategory sub = saveSubcategory(sourceCat, "P2 Update Sub");
        Product existingProduct = saveProduct("P2 Existing Product", initialProductCat, null);

        RaceOutcomes<Long, Long> outcomes = runConcurrentRace(
                () -> productService.updateProduct(
                        existingProduct.getId(),
                        productRequest("P2 Existing Product", sourceCat.getId(), sub.getId())).getId(),
                () -> subcategoryService.updateSubcategory(
                        sub.getId(),
                        subcategoryRequest(sub.getName(), targetCat.getId())).getCategoryId()
        );

        assertSingleWinner(outcomes, HttpStatus.BAD_REQUEST, HttpStatus.CONFLICT);

        Product committedProduct = productRepository.findById(existingProduct.getId()).orElseThrow();
        Subcategory committedSub = subcategoryRepository.findById(sub.getId()).orElseThrow();
        if (outcomes.firstResult() != null) {
            assertThat(committedSub.getCategory().getId()).isEqualTo(sourceCat.getId());
            assertThat(committedProduct.getCategory().getId()).isEqualTo(sourceCat.getId());
            assertThat(committedProduct.getSubcategory().getId()).isEqualTo(sub.getId());
        } else {
            assertThat(committedSub.getCategory().getId()).isEqualTo(targetCat.getId());
            assertThat(committedProduct.getCategory().getId()).isEqualTo(initialProductCat.getId());
            assertThat(committedProduct.getSubcategory()).isNull();
        }
    }

    @Test
    void concurrentProductCreationAndSubcategoryDeletionSerializeSafely() throws Exception {
        Category cat = saveCategory("P2 Delete Sub Cat");
        Subcategory sub = saveSubcategory(cat, "P2 Delete Target Sub");

        RaceOutcomes<Long, Void> outcomes = runConcurrentRace(
                () -> productService.createProduct(productRequest("P2 Sub Delete Product", cat.getId(), sub.getId())).getId(),
                () -> {
                    subcategoryService.deleteSubcategory(sub.getId());
                    return null;
                }
        );

        assertSingleWinner(outcomes, HttpStatus.NOT_FOUND, HttpStatus.CONFLICT);
        if (outcomes.firstResult() != null) {
            assertThat(subcategoryRepository.findById(sub.getId())).isPresent();
            assertThat(productRepository.findAll()).hasSize(1);
        } else {
            assertThat(subcategoryRepository.findById(sub.getId())).isEmpty();
            assertThat(productRepository.findAll()).isEmpty();
        }
    }

    @Test
    void concurrentProductCreationAndCategorySubcategorySyncSerializeSafely() throws Exception {
        Category cat = saveCategory("P2 Sync Cat");
        Subcategory sub = saveSubcategory(cat, "P2 Sync Removable Sub");

        RaceOutcomes<Long, Long> outcomes = runConcurrentRace(
                () -> productService.createProduct(productRequest("P2 Sync Product", cat.getId(), sub.getId())).getId(),
                () -> categoryService.updateCategory(cat.getId(), categoryRequest(cat.getName(), List.of())).getId()
        );

        assertSingleWinner(outcomes, HttpStatus.NOT_FOUND, HttpStatus.CONFLICT);
        if (outcomes.firstResult() != null) {
            assertThat(subcategoryRepository.findById(sub.getId())).isPresent();
            assertThat(productRepository.findAll()).hasSize(1);
        } else {
            assertThat(subcategoryRepository.findById(sub.getId())).isEmpty();
            assertThat(productRepository.findAll()).isEmpty();
        }
    }

    @Test
    void concurrentProductCreationAndCategoryDeletionSerializeSafely() throws Exception {
        Category cat = saveCategory("P2 Delete Cat");
        Subcategory sub = saveSubcategory(cat, "P2 Delete Cat Sub");

        RaceOutcomes<Long, Void> outcomes = runConcurrentRace(
                () -> productService.createProduct(productRequest("P2 Cat Delete Product", cat.getId(), sub.getId())).getId(),
                () -> {
                    categoryService.deleteCategory(cat.getId());
                    return null;
                }
        );

        assertSingleWinner(outcomes, HttpStatus.NOT_FOUND, HttpStatus.CONFLICT);
        if (outcomes.firstResult() != null) {
            assertThat(categoryRepository.findById(cat.getId())).isPresent();
            assertThat(subcategoryRepository.findById(sub.getId())).isPresent();
            assertThat(productRepository.findAll()).hasSize(1);
        } else {
            assertThat(categoryRepository.findById(cat.getId())).isEmpty();
            assertThat(subcategoryRepository.findById(sub.getId())).isEmpty();
            assertThat(productRepository.findAll()).isEmpty();
        }
    }

    private Category saveCategory(String name) {
        Category c = new Category();
        c.setName(name);
        c.setGroupName(name);
        c.setEnabled(true);
        return categoryRepository.save(c);
    }

    private Subcategory saveSubcategory(Category category, String name) {
        Subcategory s = new Subcategory();
        s.setCategory(category);
        s.setName(name);
        s.setEnabled(true);
        return subcategoryRepository.save(s);
    }

    private Product saveProduct(String name, Category category, Subcategory subcategory) {
        Product p = new Product();
        p.setName(name);
        p.setCategory(category);
        p.setSubcategory(subcategory);
        p.setActive(true);
        return productRepository.save(p);
    }

    private CategoryRequestDTO categoryRequest(String name, List<String> subcategories) {
        CategoryRequestDTO dto = new CategoryRequestDTO();
        dto.setName(name);
        dto.setGroupName("Produce");
        dto.setEnabled(true);
        dto.setSubcategories(subcategories);
        return dto;
    }

    private SubcategoryRequestDTO subcategoryRequest(String name, Long categoryId) {
        SubcategoryRequestDTO dto = new SubcategoryRequestDTO();
        dto.setName(name);
        dto.setEnabled(true);
        dto.setCategoryId(categoryId);
        return dto;
    }

    private ProductRequestDTO productRequest(String name, Long categoryId, Long subcategoryId) {
        ProductRequestDTO dto = new ProductRequestDTO();
        dto.setName(name);
        dto.setCategoryId(categoryId);
        dto.setSubcategoryId(subcategoryId);
        dto.setActive(true);
        return dto;
    }

    private <A, B> RaceOutcomes<A, B> runConcurrentRace(Callable<A> first, Callable<B> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Outcome<A>> firstFuture = executor.submit(() -> executeAtBarrier(ready, start, first));
            Future<Outcome<B>> secondFuture = executor.submit(() -> executeAtBarrier(ready, start, second));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            Outcome<A> firstOutcome = firstFuture.get(30, TimeUnit.SECONDS);
            Outcome<B> secondOutcome = secondFuture.get(30, TimeUnit.SECONDS);
            return new RaceOutcomes<>(firstOutcome, secondOutcome);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private <T> Outcome<T> executeAtBarrier(CountDownLatch ready, CountDownLatch start, Callable<T> task) {
        ready.countDown();
        try {
            start.await(10, TimeUnit.SECONDS);
            return Outcome.success(task.call());
        } catch (Throwable ex) {
            return Outcome.failure(ex);
        }
    }

    private <A, B> void assertSingleWinner(
            RaceOutcomes<A, B> outcomes,
            HttpStatus expectedFirstFailure,
            HttpStatus expectedSecondFailure) {
        Outcome<A> first = outcomes.first();
        Outcome<B> second = outcomes.second();

        if (first.error == null) {
            assertThat(second.error)
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(expectedSecondFailure));
        } else {
            assertThat(first.error)
                    .isInstanceOf(ResponseStatusException.class)
                    .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(expectedFirstFailure));
            assertThat(second.error).isNull();
        }
    }

    private record Outcome<T>(T value, Throwable error) {
        static <T> Outcome<T> success(T value) {
            return new Outcome<>(value, null);
        }

        static <T> Outcome<T> failure(Throwable error) {
            return new Outcome<>(null, error);
        }
    }

    private record RaceOutcomes<A, B>(Outcome<A> first, Outcome<B> second) {
        A firstResult() {
            return first.error == null ? first.value : null;
        }
    }
}
