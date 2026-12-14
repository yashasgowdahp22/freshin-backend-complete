package com.freshin.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.freshin.backend.entity.CustomerNotificationPreference;

public interface CustomerNotificationPreferenceRepository
        extends JpaRepository<CustomerNotificationPreference, Long> {

    Optional<CustomerNotificationPreference> findByUserId(Long userId);
}
