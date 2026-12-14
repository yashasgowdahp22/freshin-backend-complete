package com.freshin.backend.dto.responseDTO;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class NotificationPreferenceResponseDTO {

    private boolean inAppEnabled;

    private boolean smsEnabled;

    private boolean whatsappEnabled;

    private boolean mobileAvailable;

    private String maskedMobile;

    private SystemChannelStatusDTO systemChannels;

    private LocalDateTime updatedAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SystemChannelStatusDTO {
        private boolean inAppEnabled;
        private boolean smsEnabled;
        private boolean whatsappEnabled;
    }
}
