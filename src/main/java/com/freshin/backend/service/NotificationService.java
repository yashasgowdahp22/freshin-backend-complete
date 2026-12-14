package com.freshin.backend.service;

import java.time.LocalDateTime;
import java.util.Objects;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.freshin.backend.config.NotificationProperties;
import com.freshin.backend.dto.requestDTO.NotificationPreferenceUpdateRequestDTO;
import com.freshin.backend.dto.responseDTO.NotificationMarkAllReadResponseDTO;
import com.freshin.backend.dto.responseDTO.NotificationPreferenceResponseDTO;
import com.freshin.backend.dto.responseDTO.NotificationResponseDTO;
import com.freshin.backend.dto.responseDTO.NotificationUnreadCountResponseDTO;
import com.freshin.backend.dto.responseDTO.PagedResponseDTO;
import com.freshin.backend.entity.CustomerNotificationPreference;
import com.freshin.backend.entity.Notification;
import com.freshin.backend.entity.User;
import com.freshin.backend.notification.MobileNumberUtils;
import com.freshin.backend.repository.CustomerNotificationPreferenceRepository;
import com.freshin.backend.repository.NotificationRepository;
import com.freshin.backend.repository.UserRepository;
import com.freshin.backend.security.SecurityUtils;

/**
 * Customer-facing in-app notification queries, read-state updates, and channel preference management.
 */
@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final CustomerNotificationPreferenceRepository preferenceRepository;
    private final UserRepository userRepository;
    private final NotificationProperties notificationProperties;
    private final SecurityUtils securityUtils;

    public NotificationService(
            NotificationRepository notificationRepository,
            CustomerNotificationPreferenceRepository preferenceRepository,
            UserRepository userRepository,
            NotificationProperties notificationProperties,
            SecurityUtils securityUtils) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.userRepository = userRepository;
        this.notificationProperties = notificationProperties;
        this.securityUtils = securityUtils;
    }

    @Transactional(readOnly = true)
    public PagedResponseDTO<NotificationResponseDTO> getMyNotifications(
            boolean unreadOnly,
            int page,
            int size) {
        Long userId = securityUtils.getCurrentUserId();
        PageRequest pageable = PageRequest.of(page, size);
        Page<Notification> resultPage = unreadOnly
                ? notificationRepository.findUnreadByUserIdWithOrder(userId, pageable)
                : notificationRepository.findByUserIdWithOrder(userId, pageable);

        return new PagedResponseDTO<>(
                resultPage.getContent().stream().map(this::toResponseDTO).toList(),
                resultPage.getNumber(),
                resultPage.getSize(),
                resultPage.getTotalElements(),
                resultPage.getTotalPages(),
                resultPage.hasNext()
        );
    }

    @Transactional(readOnly = true)
    public NotificationUnreadCountResponseDTO getUnreadCount() {
        Long userId = securityUtils.getCurrentUserId();
        return new NotificationUnreadCountResponseDTO(notificationRepository.countByUserIdAndReadFalse(userId));
    }

    @Transactional
    public NotificationResponseDTO markAsRead(Long notificationId) {
        Long userId = securityUtils.getCurrentUserId();
        Notification notification = notificationRepository.findByIdAndUserIdWithOrder(notificationId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found"));

        if (!notification.isRead()) {
            notification.setRead(true);
            notification.setReadAt(LocalDateTime.now());
            notification = notificationRepository.save(notification);
        }
        return toResponseDTO(notification);
    }

    @Transactional
    public NotificationMarkAllReadResponseDTO markAllAsRead() {
        Long userId = securityUtils.getCurrentUserId();
        int updated = notificationRepository.markAllAsRead(userId, LocalDateTime.now());
        long remaining = notificationRepository.countByUserIdAndReadFalse(userId);
        return new NotificationMarkAllReadResponseDTO(updated, remaining);
    }

    @Transactional(readOnly = true)
    public NotificationPreferenceResponseDTO getMyPreferences() {
        Long userId = securityUtils.getCurrentUserId();
        User user = findUserOrThrow(userId);
        CustomerNotificationPreference pref = preferenceRepository.findByUserId(userId).orElse(null);
        return toPreferenceDTO(user, pref);
    }

    @Transactional
    public NotificationPreferenceResponseDTO updateMyPreferences(NotificationPreferenceUpdateRequestDTO request) {
        if (request == null || (request.getInAppEnabled() == null
                && request.getSmsEnabled() == null
                && request.getWhatsappEnabled() == null)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "At least one notification channel preference must be provided");
        }

        Long userId = securityUtils.getCurrentUserId();
        User user = userRepository.findByIdForUpdate(Objects.requireNonNull(userId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        boolean mobileValid = MobileNumberUtils.isValidMobile(
                user.getMobile(), notificationProperties.getDefaultCountryCode());
        if ((Boolean.TRUE.equals(request.getSmsEnabled()) || Boolean.TRUE.equals(request.getWhatsappEnabled()))
                && !mobileValid) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A valid registered mobile number is required to enable SMS or WhatsApp notifications");
        }

        CustomerNotificationPreference pref = preferenceRepository.findByUserId(userId)
                .orElseGet(() -> {
                    CustomerNotificationPreference created = new CustomerNotificationPreference();
                    created.setUser(user);
                    created.setInAppEnabled(true);
                    created.setSmsEnabled(false);
                    created.setWhatsappEnabled(false);
                    return created;
                });

        if (request.getInAppEnabled() != null) {
            pref.setInAppEnabled(request.getInAppEnabled());
        }
        if (request.getSmsEnabled() != null) {
            pref.setSmsEnabled(request.getSmsEnabled());
        }
        if (request.getWhatsappEnabled() != null) {
            pref.setWhatsappEnabled(request.getWhatsappEnabled());
        }

        CustomerNotificationPreference saved = preferenceRepository.save(pref);
        return toPreferenceDTO(user, saved);
    }

    public NotificationResponseDTO toResponseDTO(Notification notification) {
        NotificationResponseDTO dto = new NotificationResponseDTO();
        dto.setId(notification.getId());
        if (notification.getOrder() != null) {
            dto.setOrderId(notification.getOrder().getId());
            dto.setOrderNumber(notification.getOrder().getOrderNumber());
        }
        dto.setType(notification.getType());
        dto.setTitle(notification.getTitle());
        dto.setMessage(notification.getMessage());
        dto.setRead(notification.isRead());
        dto.setReadAt(notification.getReadAt());
        dto.setCreatedAt(notification.getCreatedAt());
        return dto;
    }

    private NotificationPreferenceResponseDTO toPreferenceDTO(
            User user,
            CustomerNotificationPreference pref) {
        boolean mobileValid = MobileNumberUtils.isValidMobile(
                user.getMobile(), notificationProperties.getDefaultCountryCode());

        NotificationPreferenceResponseDTO dto = new NotificationPreferenceResponseDTO();
        dto.setInAppEnabled(pref != null ? pref.isInAppEnabled() : true);
        dto.setSmsEnabled(pref != null && pref.isSmsEnabled());
        dto.setWhatsappEnabled(pref != null && pref.isWhatsappEnabled());
        dto.setMobileAvailable(mobileValid);
        dto.setMaskedMobile(mobileValid ? MobileNumberUtils.maskMobile(user.getMobile()) : null);
        dto.setSystemChannels(new NotificationPreferenceResponseDTO.SystemChannelStatusDTO(
                notificationProperties.getInApp().isEnabled(),
                notificationProperties.getSms().isEnabled(),
                notificationProperties.getWhatsapp().isEnabled()));
        dto.setUpdatedAt(pref != null ? pref.getUpdatedAt() : null);
        return dto;
    }

    private User findUserOrThrow(Long userId) {
        return userRepository.findById(Objects.requireNonNull(userId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }
}
