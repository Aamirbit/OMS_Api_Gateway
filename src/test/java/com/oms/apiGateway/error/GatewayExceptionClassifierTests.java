package com.oms.apiGateway.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.support.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class GatewayExceptionClassifierTests {

    private final GatewayExceptionClassifier classifier = new GatewayExceptionClassifier();

    @Test
    void classifiesUnmatchedRouteAsNotFound() {
        assertThat(classifier.classify(new ResponseStatusException(HttpStatus.NOT_FOUND)))
                .isEqualTo(GatewayErrorCode.ROUTE_NOT_FOUND);
    }

    @Test
    void classifiesGatewayServiceInstanceFailureAsUnavailable() {
        assertThat(classifier.classify(new NotFoundException("No service instance")))
                .isEqualTo(GatewayErrorCode.SERVICE_UNAVAILABLE);
        assertThat(classifier.classify(NotFoundException.create(true, "No service instance")))
                .isEqualTo(GatewayErrorCode.SERVICE_UNAVAILABLE);
    }

    @Test
    void classifiesNestedConnectionAndTimeoutCauses() {
        assertThat(classifier.classify(new RuntimeException("upstream error", new ConnectException())))
                .isEqualTo(GatewayErrorCode.UPSTREAM_UNAVAILABLE);
        assertThat(classifier.classify(new RuntimeException("upstream error", new TimeoutException())))
                .isEqualTo(GatewayErrorCode.GATEWAY_TIMEOUT);
        assertThat(classifier.classify(new ConnectTimeoutException("connection timed out")))
                .isEqualTo(GatewayErrorCode.GATEWAY_TIMEOUT);
        assertThat(classifier.classify(ReadTimeoutException.INSTANCE))
                .isEqualTo(GatewayErrorCode.GATEWAY_TIMEOUT);
    }

    @Test
    void usesSanitizedInternalErrorForUnknownFailures() {
        assertThat(classifier.classify(new IllegalStateException("sensitive internal detail")))
                .isEqualTo(GatewayErrorCode.INTERNAL_GATEWAY_ERROR);
    }
}
