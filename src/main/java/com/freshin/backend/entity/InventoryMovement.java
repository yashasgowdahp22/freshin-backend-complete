
package com.freshin.backend.entity;

import java.time.LocalDateTime;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(
    name = "inventory_movements",
    indexes = {
        @Index(name = "idx_inventory_movement_listing_created", columnList = "vendor_listing_id, created_at")
    }
)
@Getter
@Setter
@NoArgsConstructor
public class InventoryMovement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_listing_id", nullable = false)
    private VendorListing vendorListing;

    @Column(nullable = false)
    private Integer previousStock;

    @Column(nullable = false)
    private Integer quantityChanged;

    @Column(nullable = false)
    private Integer newStock;

    @Column(nullable = false, length = 30)
    private String movementType;

    @Column(length = 500)
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by")
    private User changedBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
