package com.freshin.backend.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.freshin.backend.dto.requestDTO.NotificationPreferenceUpdateRequestDTO;
import com.freshin.backend.dto.responseDTO.NotificationMarkAllReadResponseDTO;
import com.freshin.backend.dto.responseDTO.NotificationPreferenceResponseDTO;
import com.freshin.backend.dto.responseDTO.NotificationResponseDTO;
import com.freshin.backend.dto.responseDTO.NotificationUnreadCountResponseDTO;
import com.freshin.backend.dto.responseDTO.PagedResponseDTO;
import com.freshin.backend.service.NotificationService;

@RestController
@RequestMapping("/api/notifications")
@PreAuthorize("hasRole('CUSTOMER')")
@Validated
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ResponseEntity<PagedResponseDTO<NotificationResponseDTO>> getMyNotifications(
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(notificationService.getMyNotifications(unreadOnly, page, size));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<NotificationUnreadCountResponseDTO> getUnreadCount() {
        return ResponseEntity.ok(notificationService.getUnreadCount());
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<NotificationResponseDTO> markAsRead(@PathVariable Long id) {
        return ResponseEntity.ok(notificationService.markAsRead(id));
    }

    @PatchMapping("/read-all")
    public ResponseEntity<NotificationMarkAllReadResponseDTO> markAllAsRead() {
        return ResponseEntity.ok(notificationService.markAllAsRead());
    }

    @GetMapping("/preferences")
    public ResponseEntity<NotificationPreferenceResponseDTO> getMyPreferences() {
        return ResponseEntity.ok(notificationService.getMyPreferences());
    }

    @PutMapping("/preferences")
    public ResponseEntity<NotificationPreferenceResponseDTO> updateMyPreferences(
            @Valid @RequestBody NotificationPreferenceUpdateRequestDTO request) {
        return ResponseEntity.ok(notificationService.updateMyPreferences(request));
    }

    @PatchMapping("/preferences")
    public ResponseEntity<NotificationPreferenceResponseDTO> patchMyPreferences(
            @Valid @RequestBody NotificationPreferenceUpdateRequestDTO request) {
        return ResponseEntity.ok(notificationService.updateMyPreferences(request));
    }
}
