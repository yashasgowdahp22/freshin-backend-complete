package com.freshin.backend.dto.requestDTO;

import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class OrderCancelRequestDTO {

    @Size(max = 500)
    private String reason;
}
