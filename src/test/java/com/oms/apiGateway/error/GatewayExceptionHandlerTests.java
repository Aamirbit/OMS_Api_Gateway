package com.oms.apiGateway.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.apiGateway.correlation.CorrelationIdContext;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

class GatewayExceptionHandlerTests {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final GatewayExceptionHandler handler =
            new GatewayExceptionHandler(new GatewayExceptionClassifier(), objectMapper);

    @Test
    void writesSanitizedErrorWithTheResolvedCorrelationId() throws Exception {
        var exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/orders/42").build());
        exchange.getAttributes().put(CorrelationIdContext.EXCHANGE_ATTRIBUTE, "request-id-42");

        handler.handle(exchange, new IllegalStateException("secret database host")).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIdContext.HEADER_NAME))
                .isEqualTo("request-id-42");
        JsonNode body = objectMapper.readTree(exchange.getResponse().getBodyAsString().block());
        assertThat(body.get("correlationId").asText()).isEqualTo("request-id-42");
        assertThat(body.get("path").asText()).isEqualTo("/api/v1/orders/42");
        assertThat(body.get("message").asText()).doesNotContain("secret database host");
        assertThat(body.toString()).doesNotContain("secret database host");
    }

    @Test
    void doesNotRewriteAnAlreadyCommittedResponse() {
        var exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/test/stream").build());
        exchange.getResponse().getHeaders().set(CorrelationIdContext.HEADER_NAME, "stream-id");
        exchange.getResponse().setStatusCode(HttpStatus.OK);
        exchange.getResponse().setComplete().block();

        assertThatThrownBy(() -> handler.handle(exchange, new RuntimeException("stream failed")).block())
                .hasMessage("stream failed");
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIdContext.HEADER_NAME))
                .isEqualTo("stream-id");
    }
}
