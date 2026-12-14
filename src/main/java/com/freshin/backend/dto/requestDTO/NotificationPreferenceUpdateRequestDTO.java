package com.freshin.backend.dto.requestDTO;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class NotificationPreferenceUpdateRequestDTO {

    private Boolean inAppEnabled;

    private Boolean smsEnabled;

    private Boolean whatsappEnabled;
}
