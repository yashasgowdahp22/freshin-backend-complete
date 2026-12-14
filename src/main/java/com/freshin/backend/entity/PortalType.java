package com.freshin.backend.entity;

/**
 * Portal scope used to isolate password reset tokens between customer and admin workflows.
 */
public enum PortalType {
    CUSTOMER("CUSTOMER", "Fresh.in Customer Portal"),
    ADMIN("ADMIN", "Fresh.in Admin Portal");

    private final String requiredRole;
    private final String displayLabel;

    PortalType(String requiredRole, String displayLabel) {
        this.requiredRole = requiredRole;
        this.displayLabel = displayLabel;
    }

    public String requiredRole() {
        return requiredRole;
    }

    public String displayLabel() {
        return displayLabel;
    }
}
