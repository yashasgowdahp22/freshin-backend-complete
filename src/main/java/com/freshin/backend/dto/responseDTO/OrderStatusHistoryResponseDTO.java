package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class OrderStatusHistoryResponseDTO {

    private Long id;

    private String previousStatus;

    private String newStatus;

    private String changedByName;

    private String description;

    private LocalDateTime changedAt;
}
