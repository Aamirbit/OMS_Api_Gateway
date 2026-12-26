package com.oms.apiGateway.error;

import java.net.URI;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.apiGateway.correlation.CorrelationIdContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayExceptionHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayExceptionHandler.class);

    private final GatewayExceptionClassifier classifier;
    private final ObjectMapper objectMapper;

    public GatewayExceptionHandler(GatewayExceptionClassifier classifier, ObjectMapper objectMapper) {
        this.classifier = classifier;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        String correlationId = correlationId(exchange);
        String path = originalPath(exchange);

        if (exchange.getResponse().isCommitted()) {
            log.error("Gateway request failed after response was committed correlationId={} path={}",
                    correlationId, path, failure);
            return Mono.error(failure);
        }

        GatewayErrorCode errorCode = classifier.classify(failure);
        log.error("Gateway request failed correlationId={} status={} errorCode={} path={}",
                correlationId, errorCode.getStatus().value(), errorCode.name(), path, failure);

        HttpHeaders headers = exchange.getResponse().getHeaders();
        headers.remove(HttpHeaders.CONTENT_LENGTH);
        headers.remove(HttpHeaders.TRANSFER_ENCODING);
        headers.remove(HttpHeaders.CONTENT_ENCODING);
        headers.setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().setStatusCode(HttpStatusCode.valueOf(errorCode.getStatus().value()));

        GatewayErrorResponse body = new GatewayErrorResponse(
                Instant.now().toString(),
                errorCode.getStatus().value(),
                errorCode.name(),
                errorCode.getMessage(),
                path,
                correlationId);

        try {
            byte[] serialized = objectMapper.writeValueAsBytes(body);
            DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(serialized);
            return exchange.getResponse().writeWith(Mono.just(buffer));
        } catch (JsonProcessingException serializationFailure) {
            log.error("Unable to serialize gateway error response correlationId={}", correlationId,
                    serializationFailure);
            return Mono.error(serializationFailure);
        }
    }

    private String correlationId(ServerWebExchange exchange) {
        String correlationId = exchange.getAttribute(CorrelationIdContext.EXCHANGE_ATTRIBUTE);
        if (!CorrelationIdContext.isValid(correlationId)) {
            String responseHeader = exchange.getResponse().getHeaders()
                    .getFirst(CorrelationIdContext.HEADER_NAME);
            correlationId = CorrelationIdContext.isValid(responseHeader)
                    ? responseHeader
                    : UUID.randomUUID().toString();
            exchange.getAttributes().put(CorrelationIdContext.EXCHANGE_ATTRIBUTE, correlationId);
        }
        if (!exchange.getResponse().isCommitted()) {
            exchange.getResponse().getHeaders().set(CorrelationIdContext.HEADER_NAME, correlationId);
        }
        return correlationId;
    }

    private String originalPath(ServerWebExchange exchange) {
        Set<URI> originalRequestUrls = exchange.getAttribute(
                ServerWebExchangeUtils.GATEWAY_ORIGINAL_REQUEST_URL_ATTR);
        if (originalRequestUrls != null && !originalRequestUrls.isEmpty()) {
            return originalRequestUrls.iterator().next().getRawPath();
        }
        return exchange.getRequest().getURI().getRawPath();
    }
}
