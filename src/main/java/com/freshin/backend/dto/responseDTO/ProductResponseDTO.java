
package com.freshin.backend.dto.responseDTO;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class ProductResponseDTO {

    private Long id;

    private String name;

    private String variety;

    private String originRegion;

    private String description;

    private String assetKey;

    private String imageUrl;

    private String rating;

    private String reviews;

    private String tags;

    private Long categoryId;

    private String categoryName;

    private String groupName;

    private Long subcategoryId;

    private String subcategoryName;

    private Boolean featured;

    private Boolean deal;

    private Boolean organic;

    private Boolean seasonal;

    private Boolean bestSeller;

    private Boolean imported;

    private Boolean active;

    private Long marketId;

    private String marketCode;

    private String marketLabel;

    private BigDecimal price;

    private BigDecimal originalPrice;

    private String unit;

    private String discountLabel;

    private Integer stockQuantity;

    private String availabilityStatus;

    private Long soldCount;

    private List<VendorListingResponseDTO> vendors;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
