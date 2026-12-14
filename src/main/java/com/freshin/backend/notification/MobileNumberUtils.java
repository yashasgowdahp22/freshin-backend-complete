package com.freshin.backend.notification;

import java.util.regex.Pattern;

/**
 * Normalizes, validates, and masks customer mobile numbers without exposing raw numbers in logs.
 */
public final class MobileNumberUtils {

    private static final Pattern INDIAN_TEN_DIGIT = Pattern.compile("^[6-9]\\d{9}$");
    private static final Pattern E164_MOBILE = Pattern.compile("^\\+[1-9]\\d{7,14}$");

    private MobileNumberUtils() {
    }

    /**
     * Normalizes a registered customer mobile to E.164 when valid, or returns {@code null} when missing/invalid.
     */
    public static String normalizeToE164(String rawMobile, String defaultCountryCode) {
        if (rawMobile == null) {
            return null;
        }
        String compact = rawMobile.replaceAll("[\\s\\-()]+", "");
        if (compact.isEmpty()) {
            return null;
        }
        if (INDIAN_TEN_DIGIT.matcher(compact).matches()) {
            String prefix = (defaultCountryCode != null && !defaultCountryCode.isBlank())
                    ? defaultCountryCode.trim()
                    : "+91";
            if (!prefix.startsWith("+")) {
                prefix = "+" + prefix;
            }
            return prefix + compact;
        }
        if (E164_MOBILE.matcher(compact).matches()) {
            if (compact.startsWith("+91") && compact.length() == 13
                    && !INDIAN_TEN_DIGIT.matcher(compact.substring(3)).matches()) {
                return null;
            }
            return compact;
        }
        return null;
    }

    public static boolean isValidMobile(String rawMobile, String defaultCountryCode) {
        return normalizeToE164(rawMobile, defaultCountryCode) != null;
    }

    public static String maskMobile(String rawMobile) {
        if (rawMobile == null) {
            return null;
        }
        String digits = rawMobile.replaceAll("[^0-9]", "");
        if (digits.length() < 4) {
            return null;
        }
        String lastFour = digits.substring(digits.length() - 4);
        return "*".repeat(Math.max(4, digits.length() - 4)) + lastFour;
    }
}
