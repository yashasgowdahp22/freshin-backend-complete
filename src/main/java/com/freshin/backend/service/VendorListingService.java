package com.freshin.backend.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

import jakarta.persistence.EntityManager;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.dto.requestDTO.VendorListingRequestDTO;
import com.freshin.backend.dto.responseDTO.VendorListingResponseDTO;
import com.freshin.backend.entity.CartItem;
import com.freshin.backend.entity.Market;
import com.freshin.backend.entity.Product;
import com.freshin.backend.entity.Supplier;
import com.freshin.backend.entity.VendorListing;
import com.freshin.backend.repository.CartItemRepository;
import com.freshin.backend.repository.CartRepository;
import com.freshin.backend.repository.ProductRepository;
import com.freshin.backend.repository.VendorListingRepository;

@Service
public class VendorListingService {

    private static final int MAX_DELETE_RETRY_ATTEMPTS = 5;

    private final VendorListingRepository vendorListingRepository;
    private final ProductRepository productRepository;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final SupplierService supplierService;
    private final MarketService marketService;
    private final InventoryService inventoryService;
    private final EntityManager entityManager;
    private final TransactionTemplate writeTxTemplate;
    private final TransactionTemplate requiresNewReadTxTemplate;

    public VendorListingService(
            VendorListingRepository vendorListingRepository,
            ProductRepository productRepository,
            CartRepository cartRepository,
            CartItemRepository cartItemRepository,
            SupplierService supplierService,
            MarketService marketService,
            InventoryService inventoryService,
            EntityManager entityManager,
            TransactionTemplate transactionTemplate) {
        this.vendorListingRepository = vendorListingRepository;
        this.productRepository = productRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.supplierService = supplierService;
        this.marketService = marketService;
        this.inventoryService = inventoryService;
        this.entityManager = entityManager;
        this.writeTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.writeTxTemplate.setReadOnly(false);

        this.requiresNewReadTxTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.requiresNewReadTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTxTemplate.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public List<VendorListingResponseDTO> getListingsByProduct(Long productId) {
        if (!productRepository.existsById(productId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }
        return vendorListingRepository.findByProductIdWithDetails(productId)
                .stream()
                .map(InventoryService::toVendorListingResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<VendorListingResponseDTO> getListingsByMarket(Long marketId, boolean availableOnly) {
        marketService.findMarketEntityById(marketId);
        List<VendorListing> listings = availableOnly
                ? vendorListingRepository.findActiveByMarketId(marketId)
                : vendorListingRepository.findAll((root, query, cb) -> cb.equal(root.get("market").get("id"), marketId));
        return listings.stream()
                .map(InventoryService::toVendorListingResponseDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public VendorListingResponseDTO getListingById(Long id) {
        VendorListing listing = vendorListingRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vendor listing not found"));
        return InventoryService.toVendorListingResponseDTO(listing);
    }

    @Transactional
    public VendorListingResponseDTO createListing(VendorListingRequestDTO request) {
        Product product = productRepository.findById(request.getProductId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        Supplier supplier = supplierService.findSupplierEntityById(request.getSupplierId());
        Market market = marketService.findMarketEntityById(request.getMarketId());

        if (vendorListingRepository.existsByProductIdAndSupplierIdAndMarketId(
                product.getId(), supplier.getId(), market.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A listing already exists for this product, supplier, and market");
        }

        validatePricing(request.getPrice(), request.getOriginalPrice());

        VendorListing listing = new VendorListing();
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        applyListingFields(listing, request);

        VendorListing saved;
        try {
            saved = vendorListingRepository.saveAndFlush(listing);
        } catch (DataIntegrityViolationException ex) {
            if (isForeignKeyListingProductViolation(ex)) {
                Boolean productExists = requiresNewReadTxTemplate.execute(
                        status -> productRepository.existsById(product.getId()));
                if (!Boolean.TRUE.equals(productExists)) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
                }
            }
            if (isUniqueListingViolation(ex)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "A listing already exists for this product, supplier, and market");
            }
            throw ex;
        }
        int initialStock = saved.getStockQuantity() != null ? saved.getStockQuantity() : 0;
        if (initialStock > 0) {
            inventoryService.recordMovement(
                    saved,
                    0,
                    initialStock,
                    initialStock,
                    "RESTOCK",
                    "Initial vendor listing stock",
                    inventoryService.resolveAuthenticatedUserOrNull()
            );
        }

        return InventoryService.toVendorListingResponseDTO(saved);
    }

    @Transactional
    public VendorListingResponseDTO updateListing(Long id, VendorListingRequestDTO request) {
        VendorListing listing = vendorListingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vendor listing not found"));

        Product product = productRepository.findById(request.getProductId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        Supplier supplier = supplierService.findSupplierEntityById(request.getSupplierId());
        Market market = marketService.findMarketEntityById(request.getMarketId());

        vendorListingRepository.findByProductIdAndSupplierIdAndMarketId(
                        product.getId(), supplier.getId(), market.getId())
                .ifPresent(existing -> {
                    if (!existing.getId().equals(id)) {
                        throw new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Another listing already exists for this product, supplier, and market");
                    }
                });

        validatePricing(request.getPrice(), request.getOriginalPrice());

        int previousStock = listing.getStockQuantity() != null ? listing.getStockQuantity() : 0;
        listing.setProduct(product);
        listing.setSupplier(supplier);
        listing.setMarket(market);
        applyListingFields(listing, request);

        VendorListing saved = vendorListingRepository.save(listing);
        int newStock = saved.getStockQuantity() != null ? saved.getStockQuantity() : 0;
        if (newStock != previousStock) {
            inventoryService.recordMovement(
                    saved,
                    previousStock,
                    newStock - previousStock,
                    newStock,
                    newStock > previousStock ? "RESTOCK" : "MANUAL_ADJUSTMENT",
                    "Vendor listing stock updated",
                    inventoryService.resolveAuthenticatedUserOrNull()
            );
        }

        return InventoryService.toVendorListingResponseDTO(saved);
    }

    public void deleteListing(Long id) {
        boolean outerTransactionActive = TransactionSynchronizationManager.isActualTransactionActive();
        if (!outerTransactionActive) {
            Long preCheckOrderItems = requiresNewReadTxTemplate.execute(status -> countOrderItemsForListing(id));
            if (preCheckOrderItems != null && preCheckOrderItems > 0) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Cannot delete vendor listing referenced by orders; mark it unavailable instead");
            }
        }

        for (int attempt = 1; ; attempt++) {
            try {
                writeTxTemplate.executeWithoutResult(status -> executeDeleteListingInWriteTx(id));
                return;
            } catch (RetryableDeletionRaceException ex) {
                if (outerTransactionActive || attempt >= MAX_DELETE_RETRY_ATTEMPTS) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Vendor listing is being added to a cart concurrently; please retry");
                }
            }
        }
    }

    private void executeDeleteListingInWriteTx(Long id) {
        // Gather scalar cart IDs before locking so Cart -> CartItems -> VendorListing order is preserved
        List<Long> cartIds = cartItemRepository.findDistinctCartIdsByVendorListingIdOrderByCartIdAsc(id);
        if (!cartIds.isEmpty()) {
            cartRepository.findAllByIdInForUpdate(cartIds);
            for (Long cartId : cartIds) {
                List<CartItem> lockedItems = cartItemRepository.findByCartIdForUpdate(cartId);
                for (CartItem item : lockedItems) {
                    if (item.getVendorListing() != null && id.equals(item.getVendorListing().getId())) {
                        cartItemRepository.delete(item);
                    }
                }
            }
            cartItemRepository.flush();
        }

        VendorListing listing = vendorListingRepository.findByIdOnlyForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vendor listing not found"));

        Long sameTxOrderItemCount = countOrderItemsForListing(id);
        Long committedOrderItemCount = requiresNewReadTxTemplate.execute(status -> countOrderItemsForListing(id));
        if ((sameTxOrderItemCount != null && sameTxOrderItemCount > 0)
                || (committedOrderItemCount != null && committedOrderItemCount > 0)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete vendor listing referenced by orders; mark it unavailable instead");
        }

        boolean sameTxMissedCartItems = cartItemRepository.existsByVendorListingId(id);
        Boolean committedMissedCartItems = requiresNewReadTxTemplate.execute(status ->
                cartIds.isEmpty()
                        ? cartItemRepository.existsByVendorListingId(id)
                        : cartItemRepository.existsByVendorListingIdAndCartIdNotIn(id, cartIds));
        if (sameTxMissedCartItems || Boolean.TRUE.equals(committedMissedCartItems)) {
            throw new RetryableDeletionRaceException();
        }

        entityManager.createQuery("DELETE FROM InventoryMovement im WHERE im.vendorListing.id = :listingId")
                .setParameter("listingId", id)
                .executeUpdate();

        vendorListingRepository.delete(listing);
        vendorListingRepository.flush();
    }

    private Long countOrderItemsForListing(Long listingId) {
        return entityManager.createQuery(
                        "SELECT COUNT(oi) FROM OrderItem oi WHERE oi.vendorListing.id = :listingId",
                        Long.class)
                .setParameter("listingId", listingId)
                .getSingleResult();
    }

    private boolean isForeignKeyListingProductViolation(DataIntegrityViolationException ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof ConstraintViolationException cve) {
                String constraintName = cve.getConstraintName();
                if (constraintName != null && !constraintName.isBlank()) {
                    String upper = constraintName.toUpperCase(Locale.ROOT);
                    if (upper.contains("FK_LISTING_PRODUCT")) {
                        return true;
                    }
                    if (upper.contains("UK_LISTING_PRODUCT_SUPPLIER_MARKET")
                            || upper.contains("FK_LISTING_SUPPLIER")
                            || upper.contains("FK_LISTING_MARKET")) {
                        return false;
                    }
                }
                SQLException nestedSql = cve.getSQLException();
                if (nestedSql != null && isListingProductForeignKeySqlException(nestedSql)) {
                    return true;
                }
            }
            if (cursor instanceof SQLException sqlEx && isListingProductForeignKeySqlException(sqlEx)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        String topMsg = ex.getMessage() != null ? ex.getMessage().toUpperCase(Locale.ROOT) : "";
        return topMsg.contains("FK_LISTING_PRODUCT");
    }

    private boolean isListingProductForeignKeySqlException(SQLException sqlEx) {
        String sqlState = sqlEx.getSQLState();
        boolean isForeignKeyError = "23506".equals(sqlState)
                || ("23000".equals(sqlState) && sqlEx.getErrorCode() == 1452);
        if (!isForeignKeyError) {
            return false;
        }
        String msg = sqlEx.getMessage() != null ? sqlEx.getMessage().toUpperCase(Locale.ROOT) : "";
        if (msg.contains("FK_LISTING_SUPPLIER") || msg.contains("FK_LISTING_MARKET")) {
            return false;
        }
        return msg.contains("FK_LISTING_PRODUCT")
                || (msg.contains("PRODUCT_ID") && msg.contains("PRODUCTS"));
    }

    private boolean isUniqueListingViolation(DataIntegrityViolationException ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof ConstraintViolationException cve) {
                String constraintName = cve.getConstraintName();
                if (constraintName != null && !constraintName.isBlank()) {
                    String upper = constraintName.toUpperCase(Locale.ROOT);
                    if (upper.contains("UK_LISTING_PRODUCT_SUPPLIER_MARKET")) {
                        return true;
                    }
                    if (upper.contains("FK_")) {
                        return false;
                    }
                }
                SQLException nestedSql = cve.getSQLException();
                if (nestedSql != null && isUniqueListingSqlException(nestedSql)) {
                    return true;
                }
            }
            if (cursor instanceof SQLException sqlEx && isUniqueListingSqlException(sqlEx)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        String topMsg = ex.getMessage() != null ? ex.getMessage().toUpperCase(Locale.ROOT) : "";
        return topMsg.contains("UK_LISTING_PRODUCT_SUPPLIER_MARKET");
    }

    private boolean isUniqueListingSqlException(SQLException sqlEx) {
        String sqlState = sqlEx.getSQLState();
        boolean isDuplicateKey = "23505".equals(sqlState)
                || ("23000".equals(sqlState) && sqlEx.getErrorCode() == 1062);
        if (!isDuplicateKey) {
            return false;
        }
        String msg = sqlEx.getMessage() != null ? sqlEx.getMessage().toUpperCase(Locale.ROOT) : "";
        return msg.contains("UK_LISTING_PRODUCT_SUPPLIER_MARKET")
                || (msg.contains("VENDOR_LISTINGS") && !msg.contains("FK_"));
    }

    private static final class RetryableDeletionRaceException extends RuntimeException {
    }

    private void applyListingFields(VendorListing listing, VendorListingRequestDTO request) {
        listing.setPrice(request.getPrice());
        listing.setOriginalPrice(request.getOriginalPrice());
        listing.setUnit(request.getUnit().trim());
        listing.setDiscountLabel(resolveDiscountLabel(
                request.getDiscountLabel(), request.getPrice(), request.getOriginalPrice()));
        listing.setSeasonalNote(trimOrNull(request.getSeasonalNote()));
        listing.setStockQuantity(request.getStockQuantity() != null ? request.getStockQuantity() : 0);
        listing.setLowStockThreshold(request.getLowStockThreshold() != null ? request.getLowStockThreshold() : 10);
        listing.setAvailable(request.getAvailable() != null ? request.getAvailable() : Boolean.TRUE);
    }

    public static void validatePricing(BigDecimal price, BigDecimal originalPrice) {
        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Price must be greater than zero");
        }
        if (originalPrice != null && originalPrice.compareTo(price) < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Original price must be greater than or equal to selling price");
        }
    }

    public static String resolveDiscountLabel(String requestedLabel, BigDecimal price, BigDecimal originalPrice) {
        if (requestedLabel != null && !requestedLabel.trim().isEmpty()) {
            return requestedLabel.trim();
        }
        if (originalPrice != null && price != null && originalPrice.compareTo(price) > 0) {
            BigDecimal percent = originalPrice.subtract(price)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(originalPrice, 0, RoundingMode.HALF_UP);
            if (percent.intValue() > 0) {
                return percent.intValue() + "% OFF";
            }
        }
        return null;
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
