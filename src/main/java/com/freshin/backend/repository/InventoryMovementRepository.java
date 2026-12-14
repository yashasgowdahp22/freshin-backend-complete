
package com.freshin.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.freshin.backend.entity.InventoryMovement;

public interface InventoryMovementRepository extends JpaRepository<InventoryMovement, Long> {

    @Query("SELECT im FROM InventoryMovement im JOIN FETCH im.vendorListing vl JOIN FETCH vl.product JOIN FETCH vl.market LEFT JOIN FETCH im.changedBy ORDER BY im.createdAt DESC")
    List<InventoryMovement> findAllWithDetailsOrderByCreatedAtDesc();

    @Query("SELECT im FROM InventoryMovement im JOIN FETCH im.vendorListing vl JOIN FETCH vl.product JOIN FETCH vl.market LEFT JOIN FETCH im.changedBy WHERE vl.id = :listingId ORDER BY im.createdAt DESC")
    List<InventoryMovement> findByVendorListingIdWithDetails(@Param("listingId") Long listingId);
}
