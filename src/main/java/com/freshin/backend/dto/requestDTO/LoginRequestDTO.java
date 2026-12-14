
package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class LoginRequestDTO {

    @Size(max = 254)
    private String emailOrMobile;

    @Size(max = 254)
    private String identifier;

    @Size(max = 254)
    private String email;

    @NotBlank(message = "Password is required")
    @Size(max = 100, message = "Password length exceeds maximum limit")
    private String password;

    public String resolveIdentifier() {
        if (emailOrMobile != null && !emailOrMobile.isBlank()) {
            return emailOrMobile.trim();
        }
        if (identifier != null && !identifier.isBlank()) {
            return identifier.trim();
        }
        return email != null ? email.trim() : null;
    }

    @AssertTrue(message = "Email or mobile number is required")
    public boolean hasIdentifier() {
        String resolved = resolveIdentifier();
        return resolved != null && !resolved.isEmpty();
    }
}
