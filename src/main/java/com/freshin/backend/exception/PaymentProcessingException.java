package com.freshin.backend.exception;

import org.springframework.http.HttpStatus;

public class PaymentProcessingException extends RuntimeException {

    private final HttpStatus status;
    private final Integer upstreamStatusCode;
    private final String gatewayErrorCode;
    private final String gatewayErrorType;

    public PaymentProcessingException(HttpStatus status, String message) {
        this(status, null, null, null, message);
    }

    public PaymentProcessingException(
            HttpStatus status,
            Integer upstreamStatusCode,
            String gatewayErrorCode,
            String gatewayErrorType,
            String message) {
        super(message);
        this.status = status;
        this.upstreamStatusCode = upstreamStatusCode;
        this.gatewayErrorCode = gatewayErrorCode;
        this.gatewayErrorType = gatewayErrorType;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public Integer getUpstreamStatusCode() {
        return upstreamStatusCode;
    }

    public String getGatewayErrorCode() {
        return gatewayErrorCode;
    }

    public String getGatewayErrorType() {
        return gatewayErrorType;
    }
}
