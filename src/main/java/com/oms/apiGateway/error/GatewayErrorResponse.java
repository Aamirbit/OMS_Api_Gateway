package com.oms.apiGateway.error;

public record GatewayErrorResponse(
        String timestamp,
        int status,
        String errorCode,
        String message,
        String path,
        String correlationId) {
}
