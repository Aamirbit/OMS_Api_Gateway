package com.oms.apiGateway.error;

import org.springframework.http.HttpStatus;

public enum GatewayErrorCode {

    ROUTE_NOT_FOUND(HttpStatus.NOT_FOUND, "No route is available for this request."),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The requested service is temporarily unavailable."),
    UPSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The requested service is temporarily unavailable."),
    GATEWAY_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "The requested service did not respond in time."),
    INTERNAL_GATEWAY_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected gateway error occurred.");

    private final HttpStatus status;
    private final String message;

    GatewayErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }
}
