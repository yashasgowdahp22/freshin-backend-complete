package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import com.freshin.backend.entity.NotificationType;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class NotificationResponseDTO {

    private Long id;

    private Long orderId;

    private String orderNumber;

    private NotificationType type;

    private String title;

    private String message;

    private boolean read;

    private LocalDateTime readAt;

    private LocalDateTime createdAt;
}
