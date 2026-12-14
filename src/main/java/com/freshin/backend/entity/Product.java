
package com.freshin.backend.entity;

import java.time.LocalDateTime;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(
    name = "products",
    indexes = {
        @Index(name = "idx_product_category", columnList = "category_id, subcategory_id"),
        @Index(name = "idx_product_name", columnList = "name")
    }
)
@Getter
@Setter
@NoArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(length = 100)
    private String variety;

    @Column(name = "origin_region", length = 120)
    private String originRegion;

    @Column(length = 1000)
    private String description;

    @Column(name = "asset_key", length = 120)
    private String assetKey;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(length = 20)
    private String rating;

    @Column(length = 30)
    private String reviews;

    @Column(length = 500)
    private String tags;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subcategory_id")
    private Subcategory subcategory;

    @Column(nullable = false)
    private Boolean featured = false;

    @Column(nullable = false)
    private Boolean deal = false;

    @Column(nullable = false)
    private Boolean organic = false;

    @Column(nullable = false)
    private Boolean seasonal = false;

    @Column(name = "best_seller", nullable = false)
    private Boolean bestSeller = false;

    @Column(nullable = false)
    private Boolean imported = false;

    @Column(nullable = false)
    private Boolean active = true;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
