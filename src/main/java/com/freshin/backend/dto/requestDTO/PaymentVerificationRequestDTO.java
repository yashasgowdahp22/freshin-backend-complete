
package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class PaymentVerificationRequestDTO {

    @NotNull
    @Positive
    private Long paymentId;

    @Size(max = 150)
    private String gatewayOrderId;

    @Size(max = 150)
    private String gatewayPaymentId;

    @Size(max = 150)
    private String gatewaySignature;
}
