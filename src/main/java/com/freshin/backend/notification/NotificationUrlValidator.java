package com.freshin.backend.notification;

import java.net.URI;
import java.util.Locale;

/**
 * Validates external notification provider endpoint URIs safely.
 */
public final class NotificationUrlValidator {

    private NotificationUrlValidator() {
    }

    public static URI parseValidatedHttpUri(String rawUrl, String endpointLabel) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            throw new IllegalArgumentException(endpointLabel + " is not configured");
        }
        URI uri = URI.create(rawUrl.trim());
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException(endpointLabel + " must use http or https scheme");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException(endpointLabel + " must include a valid host");
        }
        if (uri.getUserInfo() != null && !uri.getUserInfo().isBlank()) {
            throw new IllegalArgumentException(endpointLabel + " must not embed user credentials in URL");
        }
        return uri;
    }
}
