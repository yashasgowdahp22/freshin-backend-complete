package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class ImageUploadRequestDTO {

    @NotBlank(message = "Filename is required")
    @Size(max = 255)
    private String filename;

    @NotBlank(message = "Base64 image content is required")
    @Size(max = 7500000, message = "Encoded image payload exceeds maximum allowed size")
    private String base64;
}
