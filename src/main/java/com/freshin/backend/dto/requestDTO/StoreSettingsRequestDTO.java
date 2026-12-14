
package com.freshin.backend.dto.requestDTO;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class StoreSettingsRequestDTO {

    @NotBlank(message = "Store name is required")
    @Size(min = 2, max = 150)
    private String storeName;

    @Email(message = "Enter a valid support email address")
    @Size(max = 150)
    private String supportEmail;

    @Pattern(regexp = "^$|^[0-9+\\-() ]{6,20}$", message = "Enter a valid support phone number")
    @Size(max = 20)
    private String supportPhone;

    @Size(max = 30)
    private String gstNumber;

    @NotNull(message = "Free delivery threshold is required")
    @DecimalMin("0.00")
    @DecimalMax("100000.00")
    private BigDecimal freeDeliveryThreshold;

    @NotNull(message = "Standard delivery fee is required")
    @DecimalMin("0.00")
    @DecimalMax("10000.00")
    private BigDecimal standardDeliveryFee;

    @Min(0)
    @Max(23)
    private Integer sameDayCutoffHour;
}
