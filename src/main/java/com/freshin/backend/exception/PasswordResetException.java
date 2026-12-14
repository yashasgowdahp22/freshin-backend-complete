package com.freshin.backend.exception;

import org.springframework.http.HttpStatus;

import lombok.Getter;

/**
 * Domain exception carrying HTTP status, machine-readable reset error code, and optional retry delay.
 */
@Getter
public class PasswordResetException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Long retryAfterSeconds;

    public PasswordResetException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public PasswordResetException(
            HttpStatus status,
            String code,
            String message,
            Long retryAfterSeconds) {
        super(message);
        this.status = status;
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
