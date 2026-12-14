
package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class WishlistResponseDTO {

    private Long id;

    private Long productId;

    private String productName;

    private String imageUrl;

    private String categoryName;

    private String subcategoryName;

    private Boolean organic;

    private Boolean active;

    private LocalDateTime createdAt;
}
