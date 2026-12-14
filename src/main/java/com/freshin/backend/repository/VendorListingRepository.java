
package com.freshin.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.VendorListing;

import jakarta.persistence.LockModeType;

public interface VendorListingRepository
        extends JpaRepository<VendorListing, Long>, JpaSpecificationExecutor<VendorListing> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT vl FROM VendorListing vl JOIN FETCH vl.product JOIN FETCH vl.market JOIN FETCH vl.supplier WHERE vl.id = :id")
    Optional<VendorListing> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT vl FROM VendorListing vl JOIN FETCH vl.product JOIN FETCH vl.market JOIN FETCH vl.supplier WHERE vl.id IN :ids ORDER BY vl.id ASC")
    List<VendorListing> findAllByIdInForUpdate(@Param("ids") List<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT vl FROM VendorListing vl WHERE vl.id = :id")
    Optional<VendorListing> findByIdOnlyForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT vl FROM VendorListing vl WHERE vl.id IN :ids ORDER BY vl.id ASC")
    List<VendorListing> findAllByIdInOnlyForUpdate(@Param("ids") List<Long> ids);

    @Query("SELECT vl.id FROM VendorListing vl WHERE vl.product.id = :productId ORDER BY vl.id ASC")
    List<Long> findIdsByProductIdOrderByIdAsc(@Param("productId") Long productId);

    @Query("SELECT CASE WHEN COUNT(vl) > 0 THEN true ELSE false END FROM VendorListing vl WHERE vl.product.id = :productId")
    boolean existsByProductId(@Param("productId") Long productId);

    @Query("SELECT CASE WHEN COUNT(vl) > 0 THEN true ELSE false END FROM VendorListing vl WHERE vl.product.id = :productId AND vl.id NOT IN :listingIds")
    boolean existsByProductIdAndIdNotIn(
            @Param("productId") Long productId,
            @Param("listingIds") List<Long> listingIds);

    @Query("SELECT vl.id FROM VendorListing vl WHERE vl.product.id = :productId AND vl.market.id = :marketId AND vl.available = true ORDER BY vl.price ASC, vl.id ASC")
    List<Long> findActiveIdsByProductIdAndMarketId(
            @Param("productId") Long productId,
            @Param("marketId") Long marketId);

    @Query("SELECT vl FROM VendorListing vl JOIN FETCH vl.product p JOIN FETCH p.category LEFT JOIN FETCH p.subcategory JOIN FETCH vl.supplier s JOIN FETCH vl.market m WHERE m.id = :marketId AND vl.available = true AND p.active = true ORDER BY vl.price ASC")
    List<VendorListing> findActiveByMarketId(@Param("marketId") Long marketId);

    @Query("SELECT vl FROM VendorListing vl JOIN FETCH vl.product p JOIN FETCH vl.supplier s JOIN FETCH vl.market m WHERE p.id = :productId AND vl.available = true AND m.active = true ORDER BY vl.price ASC, m.id ASC, vl.id ASC")
    List<VendorListing> findActiveByProductId(@Param("productId") Long productId);

    @Query("SELECT vl FROM VendorListing vl JOIN FETCH vl.product p JOIN FETCH vl.supplier s JOIN FETCH vl.market m WHERE p.id = :productId AND m.id = :marketId AND vl.available = true ORDER BY vl.price ASC")
    List<VendorListing> findActiveByProductIdAndMarketId(
            @Param("productId") Long productId,
            @Param("marketId") Long marketId);

    @Query("SELECT vl FROM VendorListing vl JOIN FETCH vl.product p JOIN FETCH vl.supplier s JOIN FETCH vl.market m WHERE p.id = :productId ORDER BY m.id ASC, vl.price ASC")
    List<VendorListing> findByProductIdWithDetails(@Param("productId") Long productId);

    Optional<VendorListing> findByProductIdAndSupplierIdAndMarketId(
            Long productId,
            Long supplierId,
            Long marketId);

    @Query("SELECT vl.id FROM VendorListing vl WHERE vl.product.id = :productId AND vl.supplier.id = :supplierId AND vl.market.id IN :marketIds ORDER BY vl.id ASC")
    List<Long> findIdsByProductIdAndSupplierIdAndMarketIdInOrderByIdAsc(
            @Param("productId") Long productId,
            @Param("supplierId") Long supplierId,
            @Param("marketIds") List<Long> marketIds);

    boolean existsByProductIdAndSupplierIdAndMarketId(Long productId, Long supplierId, Long marketId);

    List<VendorListing> findByProductId(Long productId);

    List<VendorListing> findByProductIdAndMarketId(Long productId, Long marketId);

    @Query("SELECT vl FROM VendorListing vl JOIN FETCH vl.product p JOIN FETCH vl.supplier s JOIN FETCH vl.market m WHERE vl.stockQuantity <= vl.lowStockThreshold OR vl.available = false ORDER BY vl.stockQuantity ASC, vl.id ASC")
    List<VendorListing> findLowOrOutOfStock();

    @Query("SELECT vl FROM VendorListing vl JOIN FETCH vl.product p JOIN FETCH vl.supplier s JOIN FETCH vl.market m WHERE vl.stockQuantity <= vl.lowStockThreshold OR vl.available = false ORDER BY vl.stockQuantity ASC, vl.id ASC")
    List<VendorListing> findLowOrOutOfStock(Pageable pageable);

    @Query("SELECT COUNT(vl) FROM VendorListing vl WHERE vl.stockQuantity <= vl.lowStockThreshold OR vl.available = false")
    long countLowOrOutOfStock();
}
