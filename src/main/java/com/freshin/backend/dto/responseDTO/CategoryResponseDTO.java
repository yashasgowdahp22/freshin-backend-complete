
package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CategoryResponseDTO {

    private Long id;

    private String name;

    private String groupName;

    private String description;

    private String imageUrl;

    private Boolean enabled;

    private Long productCount;

    private List<SubcategoryResponseDTO> subcategories;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
