
package com.freshin.backend.dto.requestDTO;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class CategoryRequestDTO {

    @NotBlank(message = "Category name is required")
    @Size(min = 2, max = 100)
    private String name;

    @Size(max = 100)
    private String groupName;

    @Size(max = 500)
    private String description;

    @Size(max = 500)
    private String imageUrl;

    private List<@NotBlank @Size(max = 100) String> subcategories;

    private Boolean enabled = true;
}
