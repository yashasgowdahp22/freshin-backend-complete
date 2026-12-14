package com.freshin.backend.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.ProductRequestDTO;
import com.freshin.backend.dto.responseDTO.PagedResponseDTO;
import com.freshin.backend.dto.responseDTO.ProductResponseDTO;
import com.freshin.backend.dto.responseDTO.VendorListingResponseDTO;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Category;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Subcategory;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.CartItemRepository;
import com.freshin.backend.repository.CartRepository;
import com.freshin.backend.repository.CategoryRepository;
import com.freshin.backend.repository.MarketRepository;
import com.freshin.backend.repository.OrderItemRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.SubcategoryRepository;
import com.freshin.backend.repository.SupplierRepository;
import com.freshin.backend.repository.VendorListingRepository;

@Service
public class ProductService {

    private static final int MAX_DELETE_RETRY_ATTEMPTS = 5;

    private final ProductRepository productRepository;
    private final CategoryService categoryService;
    private final CategoryRepository categoryRepository;
    private final SubcategoryRepository subcategoryRepository;
    private final VendorListingRepository vendorListingRepository;
    private final SupplierRepository supplierRepository;
    private final MarketRepository marketRepository;
    private final OrderItemRepository orderItemRepository;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final InventoryService inventoryService;
    private final MarketService marketService;
    private final EntityManager entityManager;
    private final TransactionTemplate writeTxTemplate;
    private final TransactionTemplate requiresNewReadTxTemplate;

    public ProductService(
            ProductRepository productRepository,
            CategoryService categoryService,
            CategoryRepository categoryRepository,
            SubcategoryRepository subcategoryRepository,
            VendorListingRepository vendorListingRepository,
            SupplierRepository supplierRepository,
            MarketRepository marketRepository,
            OrderItemRepository orderItemRepository,
            CartRepository cartRepository,
            CartItemRepository cartItemRepository,
            InventoryService inventoryService,
            MarketService marketService,
            EntityManager entityManager,
            TransactionTemplate transactionTemplate) {
        this.productRepository = productRepository;
        this.categoryService = categoryService;
        this.categoryRepository = categoryRepository;
        this.subcategoryRepository = subcategoryRepository;
        this.vendorListingRepository = vendorListingRepository;
        this.supplierRepository = supplierRepository;
        this.marketRepository = marketRepository;
        this.orderItemRepository = orderItemRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.inventoryService = inventoryService;
        this.marketService = marketService;
        this.entityManager = entityManager;
        this.writeTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.writeTxTemplate.setReadOnly(false);

        this.requiresNewReadTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.requiresNewReadTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTxTemplate.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public PagedResponseDTO<ProductResponseDTO> getCustomerCatalog(
            Long marketId,
            String category,
            String subcategory,
            String search,
            String sort,
            int page,
            int size) {

        Long resolvedMarketId = resolveCustomerMarketId(marketId);
        if (resolvedMarketId == null) {
            return paginate(List.of(), page, size);
        }
        List<VendorListing> activeListings = vendorListingRepository.findActiveByMarketId(resolvedMarketId);

        Map<Long, List<VendorListing>> listingsByProduct = new LinkedHashMap<>();
        for (VendorListing listing : activeListings) {
            Product product = listing.getProduct();
            if (product == null || !Boolean.TRUE.equals(product.getActive())) {
                continue;
            }
            if (product.getCategory() != null && !Boolean.TRUE.equals(product.getCategory().getEnabled())) {
                continue;
            }
            if (product.getSubcategory() != null && !Boolean.TRUE.equals(product.getSubcategory().getEnabled())) {
                continue;
            }
            listingsByProduct.computeIfAbsent(product.getId(), ignored -> new ArrayList<>()).add(listing);
        }

        List<List<VendorListing>> matchingProductListings = new ArrayList<>();
        for (List<VendorListing> productListings : listingsByProduct.values()) {
            Product product = productListings.get(0).getProduct();
            if (!matchesCategoryFilter(product, category)) {
                continue;
            }
            if (!matchesSubcategoryFilter(product, subcategory)) {
                continue;
            }
            if (!matchesSearch(product, productListings, search)) {
                continue;
            }
            matchingProductListings.add(productListings);
        }

        Map<Long, Long> soldCountsByProduct = matchingProductListings.isEmpty()
                ? Map.of()
                : loadSoldCountsByProduct();

        List<ProductResponseDTO> filtered = new ArrayList<>(matchingProductListings.size());
        for (List<VendorListing> productListings : matchingProductListings) {
            Product product = productListings.get(0).getProduct();
            long soldCount = soldCountsByProduct.getOrDefault(product.getId(), 0L);
            filtered.add(toProductResponseDTO(product, productListings, soldCount));
        }

        sortProducts(filtered, sort);
        return paginate(filtered, page, size);
    }

    @Transactional(readOnly = true)
    public ProductResponseDTO getPublicProductDetail(Long productId, Long marketId) {
        Product product = findProductEntityById(productId);
        if (!Boolean.TRUE.equals(product.getActive())
                || product.getCategory() == null
                || !Boolean.TRUE.equals(product.getCategory().getEnabled())
                || (product.getSubcategory() != null && !Boolean.TRUE.equals(product.getSubcategory().getEnabled()))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }

        List<VendorListing> listings;
        if (marketId != null) {
            Long activeMarketId = requireActiveMarketId(marketId);
            listings = vendorListingRepository.findActiveByProductIdAndMarketId(productId, activeMarketId);
        } else {
            listings = vendorListingRepository.findActiveByProductId(productId);
        }
        long soldCount = orderItemRepository.sumSoldQuantityByProductId(productId);
        return toProductResponseDTO(product, listings, soldCount);
    }

    @Transactional(readOnly = true)
    public ProductResponseDTO getProductDetail(Long productId, Long marketId) {
        Product product = findProductEntityById(productId);
        List<VendorListing> listings = marketId != null
                ? vendorListingRepository.findActiveByProductIdAndMarketId(productId, marketId)
                : vendorListingRepository.findByProductIdWithDetails(productId);
        long soldCount = orderItemRepository.sumSoldQuantityByProductId(productId);
        return toProductResponseDTO(product, listings, soldCount);
    }

    @Transactional(readOnly = true)
    public List<ProductResponseDTO> getAdminProducts(String search, Long categoryId, Boolean active, Long marketId) {
        Specification<Product> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (categoryId != null) {
                predicates.add(cb.equal(root.get("category").get("id"), categoryId));
            }
            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        List<Product> products = productRepository.findAll(spec);
        Map<Long, Long> soldCountsByProduct = products.isEmpty()
                ? Map.of()
                : loadSoldCountsByProduct();

        List<ProductResponseDTO> results = new ArrayList<>();
        for (Product product : products) {
            List<VendorListing> listings = marketId != null
                    ? vendorListingRepository.findByProductIdAndMarketId(product.getId(), marketId)
                    : vendorListingRepository.findByProductIdWithDetails(product.getId());
            if (!matchesSearch(product, listings, search)) {
                continue;
            }
            long soldCount = soldCountsByProduct.getOrDefault(product.getId(), 0L);
            results.add(toProductResponseDTO(product, listings, soldCount));
        }

        results.sort(Comparator.comparing(ProductResponseDTO::getId));
        return results;
    }

    @Transactional
    public ProductResponseDTO createProduct(ProductRequestDTO request) {
        Category category = lockFreshCategory(request.getCategoryId());
        Subcategory subcategory = resolveSubcategory(request.getSubcategoryId(), category.getId());

        Product product = new Product();
        applyProductFields(product, request, category, subcategory);
        Product savedProduct = productRepository.save(product);

        if (request.getPrice() != null) {
            upsertInitialOrRequestedListings(savedProduct, request);
        }

        List<VendorListing> listings = vendorListingRepository.findByProductIdWithDetails(savedProduct.getId());
        return toProductResponseDTO(savedProduct, listings, 0L);
    }

    @Transactional
    public ProductResponseDTO updateProduct(Long id, ProductRequestDTO request) {
        Product product = findProductEntityById(id);
        Category category = lockFreshCategory(request.getCategoryId());
        Subcategory subcategory = resolveSubcategory(request.getSubcategoryId(), category.getId());

        // Lock and update VendorListings before dirtying Product so Hibernate never auto-flushes Product -> VendorListing
        if (request.getPrice() != null && request.getSupplierId() != null) {
            upsertInitialOrRequestedListings(product, request);
        }

        applyProductFields(product, request, category, subcategory);
        Product savedProduct = productRepository.save(product);

        List<VendorListing> listings = vendorListingRepository.findByProductIdWithDetails(savedProduct.getId());
        long soldCount = orderItemRepository.sumSoldQuantityByProductId(savedProduct.getId());
        return toProductResponseDTO(savedProduct, listings, soldCount);
    }

    public void deleteProduct(Long id) {
        boolean outerTransactionActive = TransactionSynchronizationManager.isActualTransactionActive();
        if (!outerTransactionActive) {
            Long preCheckOrderItems = requiresNewReadTxTemplate.execute(status -> countOrderItemsForProduct(id));
            if (preCheckOrderItems != null && preCheckOrderItems > 0) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Cannot delete product with existing order history; deactivate it instead");
            }
        }

        for (int attempt = 1; ; attempt++) {
            try {
                writeTxTemplate.executeWithoutResult(status -> executeDeleteProductInWriteTx(id));
                return;
            } catch (RetryableDeletionRaceException ex) {
                if (outerTransactionActive || attempt >= MAX_DELETE_RETRY_ATTEMPTS) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Product is being modified or added to a cart concurrently; please retry");
                }
            }
        }
    }

    private void executeDeleteProductInWriteTx(Long id) {
        // Gather scalar IDs first so locking follows Carts -> CartItems -> VendorListings -> Product
        List<Long> listingIds = vendorListingRepository.findIdsByProductIdOrderByIdAsc(id);
        List<Long> cartIds = cartItemRepository.findDistinctCartIdsByProductIdOrderByCartIdAsc(id);

        if (!cartIds.isEmpty()) {
            cartRepository.findAllByIdInForUpdate(cartIds);
            for (Long cartId : cartIds) {
                List<CartItem> lockedItems = cartItemRepository.findByCartIdForUpdate(cartId);
                for (CartItem item : lockedItems) {
                    if (item.getVendorListing() != null
                            && listingIds.contains(item.getVendorListing().getId())) {
                        cartItemRepository.delete(item);
                    }
                }
            }
            cartItemRepository.flush();
        }

        List<VendorListing> lockedListings = listingIds.isEmpty()
                ? List.of()
                : vendorListingRepository.findAllByIdInOnlyForUpdate(listingIds);

        Product product = productRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));

        Long sameTxOrderItemCount = countOrderItemsForProduct(id);
        Long committedOrderItemCount = requiresNewReadTxTemplate.execute(status -> countOrderItemsForProduct(id));
        if ((sameTxOrderItemCount != null && sameTxOrderItemCount > 0)
                || (committedOrderItemCount != null && committedOrderItemCount > 0)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete product with existing order history; deactivate it instead");
        }

        boolean sameTxMissedListings = listingIds.isEmpty()
                ? vendorListingRepository.existsByProductId(id)
                : vendorListingRepository.existsByProductIdAndIdNotIn(id, listingIds);
        Boolean committedMissedListings = requiresNewReadTxTemplate.execute(status ->
                listingIds.isEmpty()
                        ? vendorListingRepository.existsByProductId(id)
                        : vendorListingRepository.existsByProductIdAndIdNotIn(id, listingIds));

        boolean sameTxMissedCartItems = cartItemRepository.existsByProductId(id);
        Boolean committedMissedCartItems = requiresNewReadTxTemplate.execute(status ->
                cartIds.isEmpty()
                        ? cartItemRepository.existsByProductId(id)
                        : cartItemRepository.existsByProductIdAndCartIdNotIn(id, cartIds));

        if (sameTxMissedListings
                || Boolean.TRUE.equals(committedMissedListings)
                || sameTxMissedCartItems
                || Boolean.TRUE.equals(committedMissedCartItems)) {
            throw new RetryableDeletionRaceException();
        }

        entityManager.createQuery("DELETE FROM Wishlist w WHERE w.product.id = :productId")
                .setParameter("productId", id)
                .executeUpdate();

        if (!lockedListings.isEmpty()) {
            List<Long> lockedListingIds = lockedListings.stream().map(VendorListing::getId).toList();
            entityManager.createQuery("DELETE FROM InventoryMovement im WHERE im.vendorListing.id IN :listingIds")
                    .setParameter("listingIds", lockedListingIds)
                    .executeUpdate();
            vendorListingRepository.deleteAll(lockedListings);
        }

        productRepository.delete(product);
        productRepository.flush();
    }

    private Long countOrderItemsForProduct(Long productId) {
        return entityManager.createQuery(
                        "SELECT COUNT(oi) FROM OrderItem oi WHERE oi.vendorListing.product.id = :productId",
                        Long.class)
                .setParameter("productId", productId)
                .getSingleResult();
    }

    private static final class RetryableDeletionRaceException extends RuntimeException {
    }

    public Product findProductEntityById(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    public ProductResponseDTO toProductResponseDTO(
            Product product,
            List<VendorListing> listings,
            long soldCount) {
        ProductResponseDTO dto = new ProductResponseDTO();
        dto.setId(product.getId());
        dto.setName(product.getName());
        dto.setVariety(product.getVariety());
        dto.setOriginRegion(product.getOriginRegion());
        dto.setDescription(product.getDescription());
        dto.setAssetKey(product.getAssetKey());
        dto.setImageUrl(product.getImageUrl());
        dto.setRating(product.getRating());
        dto.setReviews(product.getReviews());
        dto.setTags(product.getTags());
        if (product.getCategory() != null) {
            dto.setCategoryId(product.getCategory().getId());
            dto.setCategoryName(product.getCategory().getName());
            dto.setGroupName(product.getCategory().getGroupName());
        }
        if (product.getSubcategory() != null) {
            dto.setSubcategoryId(product.getSubcategory().getId());
            dto.setSubcategoryName(product.getSubcategory().getName());
        }
        dto.setFeatured(product.getFeatured());
        dto.setDeal(product.getDeal());
        dto.setOrganic(product.getOrganic());
        dto.setSeasonal(product.getSeasonal());
        dto.setBestSeller(product.getBestSeller());
        dto.setImported(product.getImported());
        dto.setActive(product.getActive());
        dto.setSoldCount(soldCount);
        dto.setCreatedAt(product.getCreatedAt());
        dto.setUpdatedAt(product.getUpdatedAt());

        List<VendorListingResponseDTO> vendorDTOs = listings == null
                ? List.of()
                : listings.stream().map(InventoryService::toVendorListingResponseDTO).toList();
        dto.setVendors(vendorDTOs);

        if (listings != null && !listings.isEmpty()) {
            VendorListing primary = listings.stream()
                    .min(Comparator.comparing(VendorListing::getPrice))
                    .orElse(listings.get(0));
            if (primary.getMarket() != null) {
                dto.setMarketId(primary.getMarket().getId());
                dto.setMarketCode(primary.getMarket().getCode());
                dto.setMarketLabel(primary.getMarket().getLabel());
            }
            dto.setPrice(primary.getPrice());
            dto.setOriginalPrice(primary.getOriginalPrice());
            dto.setUnit(primary.getUnit());
            dto.setDiscountLabel(primary.getDiscountLabel());

            int totalStock = listings.stream()
                    .mapToInt(vl -> vl.getStockQuantity() != null ? vl.getStockQuantity() : 0)
                    .sum();
            dto.setStockQuantity(totalStock);
            dto.setAvailabilityStatus(InventoryService.computeAvailabilityStatus(primary));
        } else {
            dto.setStockQuantity(0);
            dto.setAvailabilityStatus("OUT_OF_STOCK");
        }

        return dto;
    }

    private Long resolveCustomerMarketId(Long marketId) {
        if (marketId != null) {
            return requireActiveMarketId(marketId);
        }
        List<Market> activeMarkets = marketRepository.findByActiveTrueOrderByIdAsc();
        if (activeMarkets.isEmpty()) {
            return null;
        }
        return activeMarkets.get(0).getId();
    }

    private Long requireActiveMarketId(Long marketId) {
        Market market = marketService.findMarketEntityById(marketId);
        if (!Boolean.TRUE.equals(market.getActive())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected market is not active");
        }
        return market.getId();
    }

    private Category lockFreshCategory(Long categoryId) {
        Category category = categoryRepository.findByIdForUpdate(categoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
        entityManager.detach(category);
        return categoryRepository.findByIdForUpdate(categoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
    }

    private Subcategory resolveSubcategory(Long subcategoryId, Long categoryId) {
        if (subcategoryId == null) {
            return null;
        }
        Subcategory subcategory = subcategoryRepository.findByIdForUpdate(subcategoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));
        entityManager.detach(subcategory);
        subcategory = subcategoryRepository.findByIdForUpdate(subcategoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subcategory not found"));
        if (subcategory.getCategory() == null || !subcategory.getCategory().getId().equals(categoryId)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Subcategory does not belong to the selected category");
        }
        return subcategory;
    }

    private void applyProductFields(
            Product product,
            ProductRequestDTO request,
            Category category,
            Subcategory subcategory) {
        product.setName(request.getName().trim());
        product.setVariety(trimOrNull(request.getVariety()));
        product.setOriginRegion(trimOrNull(request.getOriginRegion()));
        product.setDescription(trimOrNull(request.getDescription()));
        product.setAssetKey(trimOrNull(request.getAssetKey()));
        product.setImageUrl(trimOrNull(request.getImageUrl()));
        product.setRating(hasText(request.getRating()) ? request.getRating().trim() : "4.5");
        product.setReviews(hasText(request.getReviews()) ? request.getReviews().trim() : "0");
        product.setTags(trimOrNull(request.getTags()));
        product.setCategory(category);
        product.setSubcategory(subcategory);
        product.setFeatured(Boolean.TRUE.equals(request.getFeatured()));
        product.setDeal(Boolean.TRUE.equals(request.getDeal()));
        product.setOrganic(Boolean.TRUE.equals(request.getOrganic()));
        product.setSeasonal(Boolean.TRUE.equals(request.getSeasonal()));
        product.setBestSeller(Boolean.TRUE.equals(request.getBestSeller()));
        product.setImported(Boolean.TRUE.equals(request.getImported()));
        product.setActive(request.getActive() != null ? request.getActive() : Boolean.TRUE);
    }

    private void upsertInitialOrRequestedListings(Product product, ProductRequestDTO request) {
        VendorListingService.validatePricing(request.getPrice(), request.getOriginalPrice());

        Supplier supplier = resolveSupplier(request.getSupplierId());
        List<Market> targetMarkets = resolveTargetMarkets(request.getMarketId(), request.getApplyToAllMarkets());
        if (targetMarkets.isEmpty()) {
            return;
        }
        String unit = hasText(request.getUnit()) ? request.getUnit().trim() : "1 kg";
        Integer requestedStock = request.getStockQuantity();
        int lowStockThreshold = request.getLowStockThreshold() != null ? request.getLowStockThreshold() : 10;

        List<Long> targetMarketIds = targetMarkets.stream().map(Market::getId).toList();
        List<Long> existingListingIds = vendorListingRepository
                .findIdsByProductIdAndSupplierIdAndMarketIdInOrderByIdAsc(
                        product.getId(), supplier.getId(), targetMarketIds);

        List<VendorListing> lockedExisting = existingListingIds.isEmpty()
                ? List.of()
                : vendorListingRepository.findAllByIdInForUpdate(existingListingIds);

        Map<Long, VendorListing> existingByMarketId = new LinkedHashMap<>();
        for (VendorListing existing : lockedExisting) {
            existingByMarketId.put(existing.getMarket().getId(), existing);
        }

        // Update existing listings in ascending VendorListing ID order under PESSIMISTIC_WRITE locks
        for (VendorListing listing : lockedExisting) {
            int previousStock = listing.getStockQuantity() != null ? listing.getStockQuantity() : 0;
            int newStock = requestedStock != null ? requestedStock : previousStock;

            applyListingAttributes(listing, product, supplier, listing.getMarket(), request, unit, newStock, lowStockThreshold);

            VendorListing saved = vendorListingRepository.save(listing);
            if (newStock != previousStock) {
                inventoryService.recordMovement(
                        saved,
                        previousStock,
                        newStock - previousStock,
                        newStock,
                        newStock > previousStock ? "RESTOCK" : "MANUAL_ADJUSTMENT",
                        "Product listing stock updated",
                        inventoryService.resolveAuthenticatedUserOrNull()
                );
            }
        }

        // Create any new market listings without altering existing listing stocks
        for (Market market : targetMarkets) {
            if (existingByMarketId.containsKey(market.getId())) {
                continue;
            }
            int initialStock = requestedStock != null ? requestedStock : 0;
            VendorListing listing = new VendorListing();
            listing.setAvailable(Boolean.TRUE);
            applyListingAttributes(listing, product, supplier, market, request, unit, initialStock, lowStockThreshold);

            VendorListing saved = vendorListingRepository.save(listing);
            if (initialStock > 0) {
                inventoryService.recordMovement(
                        saved,
                        0,
                        initialStock,
                        initialStock,
                        "RESTOCK",
                        "Initial product stock",
                        inventoryService.resolveAuthenticatedUserOrNull()
                );
            }
        }
    }

    private void applyListingAttributes(
            VendorListing listing,
            Product product,
            Supplier supplier,
            Market market,
            ProductRequestDTO request,
            String unit,
            int stockQuantity,
            int lowStockThreshold) {
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        listing.setPrice(request.getPrice());
        listing.setOriginalPrice(request.getOriginalPrice());
        listing.setUnit(unit);
        listing.setDiscountLabel(VendorListingService.resolveDiscountLabel(
                null, request.getPrice(), request.getOriginalPrice()));
        listing.setStockQuantity(stockQuantity);
        listing.setLowStockThreshold(lowStockThreshold);
    }

    private Supplier resolveSupplier(Long supplierId) {
        if (supplierId != null) {
            return supplierRepository.findById(supplierId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found"));
        }
        return supplierRepository.findByActiveTrueOrderByNameAsc()
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "A supplierId is required when creating initial pricing"));
    }

    private List<Market> resolveTargetMarkets(Long marketId, Boolean applyToAllMarkets) {
        if (Boolean.TRUE.equals(applyToAllMarkets)) {
            List<Market> activeMarkets = marketRepository.findByActiveTrueOrderByIdAsc();
            if (activeMarkets.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No active markets found");
            }
            return activeMarkets;
        }
        if (marketId != null) {
            return List.of(marketService.findMarketEntityById(marketId));
        }
        return List.of(marketRepository.findByActiveTrueOrderByIdAsc()
                .stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "A marketId is required when creating initial pricing")));
    }

    private boolean matchesCategoryFilter(Product product, String categoryFilter) {
        if (!hasText(categoryFilter)) {
            return true;
        }
        String normalized = categoryFilter.trim().toLowerCase(Locale.ROOT);
        if ("all".equals(normalized) || "all products".equals(normalized)) {
            return true;
        }

        String categoryName = product.getCategory() != null && product.getCategory().getName() != null
                ? product.getCategory().getName().trim().toLowerCase(Locale.ROOT)
                : "";
        String groupName = product.getCategory() != null && product.getCategory().getGroupName() != null
                ? product.getCategory().getGroupName().trim().toLowerCase(Locale.ROOT)
                : "";
        String subcategoryName = product.getSubcategory() != null && product.getSubcategory().getName() != null
                ? product.getSubcategory().getName().trim().toLowerCase(Locale.ROOT)
                : "";

        switch (normalized) {
            case "seasonal fruits":
                return Boolean.TRUE.equals(product.getSeasonal()) && categoryName.contains("fruit");
            case "organic fruits":
                return Boolean.TRUE.equals(product.getOrganic()) && categoryName.contains("fruit");
            case "imported fruits":
                return Boolean.TRUE.equals(product.getImported()) && categoryName.contains("fruit");
            case "organic vegetables":
                return Boolean.TRUE.equals(product.getOrganic()) && categoryName.contains("vegetable");
            case "seasonal vegetables":
                return Boolean.TRUE.equals(product.getSeasonal()) && categoryName.contains("vegetable");
            case "best sellers & offers":
            case "best sellers":
                return Boolean.TRUE.equals(product.getBestSeller()) || Boolean.TRUE.equals(product.getDeal());
            default:
                return categoryName.equals(normalized)
                        || groupName.equals(normalized)
                        || subcategoryName.equals(normalized);
        }
    }

    private boolean matchesSubcategoryFilter(Product product, String subcategoryFilter) {
        if (!hasText(subcategoryFilter)) {
            return true;
        }
        String normalized = subcategoryFilter.trim().toLowerCase(Locale.ROOT);
        if ("all".equals(normalized)) {
            return true;
        }
        return product.getSubcategory() != null
                && product.getSubcategory().getName() != null
                && product.getSubcategory().getName().trim().toLowerCase(Locale.ROOT).equals(normalized);
    }

    private boolean matchesSearch(Product product, List<VendorListing> listings, String search) {
        if (!hasText(search)) {
            return true;
        }
        String rawQuery = search.trim().toLowerCase(Locale.ROOT);

        StringBuilder haystack = new StringBuilder();
        appendText(haystack, product.getName());
        appendText(haystack, product.getVariety());
        appendText(haystack, product.getOriginRegion());
        appendText(haystack, product.getDescription());
        appendText(haystack, product.getTags());
        if (product.getCategory() != null) {
            appendText(haystack, product.getCategory().getName());
            appendText(haystack, product.getCategory().getGroupName());
        }
        if (product.getSubcategory() != null) {
            appendText(haystack, product.getSubcategory().getName());
        }
        if (listings != null) {
            for (VendorListing listing : listings) {
                if (listing.getSupplier() != null) {
                    appendText(haystack, listing.getSupplier().getName());
                }
            }
        }

        String normalizedHaystack = haystack.toString().toLowerCase(Locale.ROOT);
        if (matchesTermVariants(normalizedHaystack, rawQuery)) {
            return true;
        }

        String[] tokens = rawQuery.split("\\s+");
        if (tokens.length <= 1) {
            return false;
        }
        for (String token : tokens) {
            if (!matchesTermVariants(normalizedHaystack, token)) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesTermVariants(String normalizedHaystack, String term) {
        if (normalizedHaystack.contains(term) || normalizedHaystack.contains(stemTerm(term))) {
            return true;
        }
        if (term.length() > 3 && term.endsWith("y")) {
            String pluralIes = term.substring(0, term.length() - 1) + "ies";
            if (normalizedHaystack.contains(pluralIes)) {
                return true;
            }
        }
        return false;
    }

    private String stemTerm(String term) {
        if (term.length() > 4 && term.endsWith("ies")) {
            return term.substring(0, term.length() - 3) + "y";
        }
        if (term.length() > 4 && term.endsWith("oes")) {
            return term.substring(0, term.length() - 2);
        }
        if (term.length() > 3 && term.endsWith("es")) {
            return term.substring(0, term.length() - 2);
        }
        if (term.length() > 3 && term.endsWith("s") && !term.endsWith("ss")) {
            return term.substring(0, term.length() - 1);
        }
        return term;
    }

    void sortProducts(List<ProductResponseDTO> products, String sort) {
        String normalizedSort = hasText(sort) ? sort.trim().toLowerCase(Locale.ROOT) : "featured";
        switch (normalizedSort) {
            case "price-asc":
            case "price_asc":
                products.sort(Comparator.comparing(
                                ProductResponseDTO::getPrice,
                                Comparator.nullsLast(BigDecimal::compareTo))
                        .thenComparing(ProductResponseDTO::getId, Comparator.nullsLast(Long::compareTo)));
                break;
            case "price-desc":
            case "price_desc":
                products.sort(Comparator.comparing(
                                ProductResponseDTO::getPrice,
                                Comparator.nullsLast(Comparator.<BigDecimal>reverseOrder()))
                        .thenComparing(ProductResponseDTO::getId, Comparator.nullsLast(Long::compareTo)));
                break;
            case "rating":
                products.sort(Comparator.comparingDouble(this::parseRating).reversed()
                        .thenComparing(ProductResponseDTO::getId, Comparator.nullsLast(Long::compareTo)));
                break;
            case "bestseller":
            case "popular":
                products.sort(Comparator
                        .comparing((ProductResponseDTO dto) -> Boolean.TRUE.equals(dto.getBestSeller())).reversed()
                        .thenComparing(Comparator.comparingLong(
                                (ProductResponseDTO dto) -> dto.getSoldCount() != null ? dto.getSoldCount() : 0L)
                                .reversed())
                        .thenComparing(ProductResponseDTO::getId, Comparator.nullsLast(Long::compareTo)));
                break;
            default:
                products.sort(Comparator
                        .comparing((ProductResponseDTO dto) -> Boolean.TRUE.equals(dto.getFeatured())).reversed()
                        .thenComparing(ProductResponseDTO::getId, Comparator.nullsLast(Long::compareTo)));
                break;
        }
    }

    private Map<Long, Long> loadSoldCountsByProduct() {
        Map<Long, Long> soldCountsByProduct = new LinkedHashMap<>();
        for (Object[] row : orderItemRepository.aggregateTopSellingProducts()) {
            if (row[0] instanceof Number idNum && row[1] instanceof Number qtyNum) {
                soldCountsByProduct.put(idNum.longValue(), qtyNum.longValue());
            }
        }
        return soldCountsByProduct;
    }

    private double parseRating(ProductResponseDTO dto) {
        if (dto.getRating() == null || dto.getRating().isBlank()) {
            return 0.0;
        }
        try {
            return Double.parseDouble(dto.getRating().trim());
        } catch (NumberFormatException ex) {
            return 0.0;
        }
    }

    private <T> PagedResponseDTO<T> paginate(List<T> items, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? 50 : Math.min(size, 200);
        long totalElements = items.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int fromIndex = safePage * safeSize;
        if (fromIndex >= items.size()) {
            return new PagedResponseDTO<>(List.of(), safePage, safeSize, totalElements, totalPages, false);
        }
        int toIndex = Math.min(fromIndex + safeSize, items.size());
        boolean hasMore = toIndex < items.size();
        return new PagedResponseDTO<>(
                items.subList(fromIndex, toIndex),
                safePage,
                safeSize,
                totalElements,
                totalPages,
                hasMore
        );
    }

    private void appendText(StringBuilder builder, String value) {
        if (value != null && !value.isBlank()) {
            builder.append(' ').append(value);
        }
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
