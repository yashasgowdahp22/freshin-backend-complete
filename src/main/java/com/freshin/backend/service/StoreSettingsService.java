package com.freshin.backend.service;

import java.math.BigDecimal;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.freshin.backend.dto.requestDTO.StoreSettingsRequestDTO;
import com.freshin.backend.dto.responseDTO.StoreSettingsResponseDTO;
import com.freshin.backend.entity.StoreSettings;
import com.freshin.backend.repository.StoreSettingsRepository;

@Service
public class StoreSettingsService {

    private final StoreSettingsRepository storeSettingsRepository;

    public StoreSettingsService(StoreSettingsRepository storeSettingsRepository) {
        this.storeSettingsRepository = storeSettingsRepository;
    }

    @Transactional(readOnly = true)
    public StoreSettingsResponseDTO getSettings() {
        return toStoreSettingsResponseDTO(getSettingsOrDefault());
    }

    @Transactional
    public StoreSettingsResponseDTO updateSettings(StoreSettingsRequestDTO request) {
        StoreSettings settings = storeSettingsRepository.findTopByOrderByIdAsc()
                .orElseGet(this::buildDefaultSettings);
        settings.setStoreName(request.getStoreName().trim());
        settings.setSupportEmail(trimOrNull(request.getSupportEmail()));
        settings.setSupportPhone(trimOrNull(request.getSupportPhone()));
        settings.setGstNumber(trimOrNull(request.getGstNumber()));
        settings.setFreeDeliveryThreshold(request.getFreeDeliveryThreshold());
        settings.setStandardDeliveryFee(request.getStandardDeliveryFee());
        if (request.getSameDayCutoffHour() != null) {
            settings.setSameDayCutoffHour(request.getSameDayCutoffHour());
        } else if (settings.getSameDayCutoffHour() == null) {
            settings.setSameDayCutoffHour(14);
        }
        return toStoreSettingsResponseDTO(storeSettingsRepository.save(settings));
    }

    @Transactional(readOnly = true)
    public StoreSettings getSettingsOrDefault() {
        return storeSettingsRepository.findTopByOrderByIdAsc()
                .orElseGet(this::buildDefaultSettings);
    }

    public StoreSettingsResponseDTO toStoreSettingsResponseDTO(StoreSettings settings) {
        StoreSettingsResponseDTO dto = new StoreSettingsResponseDTO();
        dto.setId(settings.getId());
        dto.setStoreName(settings.getStoreName());
        dto.setSupportEmail(settings.getSupportEmail());
        dto.setSupportPhone(settings.getSupportPhone());
        dto.setGstNumber(settings.getGstNumber());
        dto.setFreeDeliveryThreshold(settings.getFreeDeliveryThreshold());
        dto.setStandardDeliveryFee(settings.getStandardDeliveryFee());
        dto.setSameDayCutoffHour(settings.getSameDayCutoffHour());
        dto.setUpdatedAt(settings.getUpdatedAt());
        return dto;
    }

    private StoreSettings buildDefaultSettings() {
        StoreSettings settings = new StoreSettings();
        settings.setStoreName("Fresh.in");
        settings.setSupportEmail("support@fresh.in");
        settings.setSupportPhone("1800-120-3456");
        settings.setFreeDeliveryThreshold(new BigDecimal("299.00"));
        settings.setStandardDeliveryFee(new BigDecimal("39.00"));
        settings.setSameDayCutoffHour(14);
        return settings;
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
