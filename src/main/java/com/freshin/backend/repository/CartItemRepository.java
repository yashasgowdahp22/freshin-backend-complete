package com.freshin.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.CartItem;

import jakarta.persistence.LockModeType;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ci FROM CartItem ci WHERE ci.cart.id = :cartId ORDER BY ci.id ASC")
    List<CartItem> findByCartIdForUpdate(@Param("cartId") Long cartId);

    @Query("SELECT DISTINCT ci.cart.id FROM CartItem ci WHERE ci.vendorListing.id = :listingId ORDER BY ci.cart.id ASC")
    List<Long> findDistinctCartIdsByVendorListingIdOrderByCartIdAsc(@Param("listingId") Long listingId);

    @Query("SELECT DISTINCT ci.cart.id FROM CartItem ci WHERE ci.vendorListing.product.id = :productId ORDER BY ci.cart.id ASC")
    List<Long> findDistinctCartIdsByProductIdOrderByCartIdAsc(@Param("productId") Long productId);

    @Query("SELECT CASE WHEN COUNT(ci) > 0 THEN true ELSE false END FROM CartItem ci WHERE ci.vendorListing.id = :listingId")
    boolean existsByVendorListingId(@Param("listingId") Long listingId);

    @Query("SELECT CASE WHEN COUNT(ci) > 0 THEN true ELSE false END FROM CartItem ci WHERE ci.vendorListing.id = :listingId AND ci.cart.id NOT IN :cartIds")
    boolean existsByVendorListingIdAndCartIdNotIn(
            @Param("listingId") Long listingId,
            @Param("cartIds") List<Long> cartIds);

    @Query("SELECT CASE WHEN COUNT(ci) > 0 THEN true ELSE false END FROM CartItem ci WHERE ci.vendorListing.product.id = :productId")
    boolean existsByProductId(@Param("productId") Long productId);

    @Query("SELECT CASE WHEN COUNT(ci) > 0 THEN true ELSE false END FROM CartItem ci WHERE ci.vendorListing.product.id = :productId AND ci.cart.id NOT IN :cartIds")
    boolean existsByProductIdAndCartIdNotIn(
            @Param("productId") Long productId,
            @Param("cartIds") List<Long> cartIds);

    Optional<CartItem> findByCartIdAndVendorListingId(Long cartId, Long vendorListingId);

    Optional<CartItem> findByIdAndCartUserId(Long id, Long userId);

    void deleteByCartId(Long cartId);
}
