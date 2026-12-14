
package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class UserResponseDTO {

    private Long id;

    private String fullName;

    private String email;

    private String mobile;

    private String role;

    private List<String> roles;

    private String status;

    private Long preferredMarketId;

    private String preferredMarketCode;

    private String preferredMarketName;

    private String preferredPaymentMethod;

    private String upiId;

    private String themePreference;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
