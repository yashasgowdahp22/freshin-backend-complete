package com.freshin.backend.dto.responseDTO;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class NotificationMarkAllReadResponseDTO {

    private int updatedCount;

    private long unreadCount;
}
