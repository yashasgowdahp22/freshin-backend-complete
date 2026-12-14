
package com.freshin.backend.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(
    name = "vendor_listings",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_listing_product_supplier_market",
            columnNames = {"product_id", "supplier_id", "market_id"}
        )
    },
    indexes = {
        @Index(name = "idx_listing_market_available", columnList = "market_id, available"),
        @Index(name = "idx_listing_product", columnList = "product_id"),
        @Index(name = "idx_listing_supplier", columnList = "supplier_id")
    }
)
@Getter
@Setter
@NoArgsConstructor
public class VendorListing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "supplier_id", nullable = false)
    private Supplier supplier;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "market_id", nullable = false)
    private Market market;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Column(precision = 10, scale = 2)
    private BigDecimal originalPrice;

    @Column(nullable = false, length = 30)
    private String unit;

    @Column(name = "discount_label", length = 50)
    private String discountLabel;

    @Column(name = "seasonal_note", length = 100)
    private String seasonalNote;

    @Column(nullable = false)
    private Integer stockQuantity = 0;

    @Column(nullable = false)
    private Integer lowStockThreshold = 10;

    @Column(nullable = false)
    private Boolean available = true;

    @Version
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
