package com.freshin.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import lombok.Getter;
import lombok.Setter;

/**
 * Environment-driven configuration for portal password reset links, expiry, and cooldowns.
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.password-reset")
public class PasswordResetProperties {

    private String customerUrl = "";

    private String adminUrl = "";

    private int expiryMinutes = 15;

    private int cooldownSeconds = 60;
}
