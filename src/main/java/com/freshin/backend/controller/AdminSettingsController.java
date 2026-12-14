package com.freshin.backend.controller;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.StoreSettingsRequestDTO;
import com.freshin.backend.dto.responseDTO.StoreSettingsResponseDTO;
import com.freshin.backend.service.StoreSettingsService;

@RestController
@RequestMapping("/api/admin/settings")
@PreAuthorize("hasRole('ADMIN')")
public class AdminSettingsController {

    private final StoreSettingsService storeSettingsService;

    public AdminSettingsController(StoreSettingsService storeSettingsService) {
        this.storeSettingsService = storeSettingsService;
    }

    @GetMapping
    public ResponseEntity<StoreSettingsResponseDTO> getSettings() {
        return ResponseEntity.ok(storeSettingsService.getSettings());
    }

    @PutMapping
    public ResponseEntity<StoreSettingsResponseDTO> updateSettings(
            @Valid @RequestBody StoreSettingsRequestDTO request) {
        return ResponseEntity.ok(storeSettingsService.updateSettings(request));
    }
}
