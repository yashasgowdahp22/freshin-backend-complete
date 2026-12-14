
package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class LoginResponseDTO {

    private String token;

    private String tokenType = "Bearer";

    private LocalDateTime expiresAt;

    private Long userId;

    private String fullName;

    private String email;

    private String mobile;

    private String role;

    private Long preferredMarketId;

    private String preferredPaymentMethod;

    private String themePreference;

    private UserResponseDTO user;
}
