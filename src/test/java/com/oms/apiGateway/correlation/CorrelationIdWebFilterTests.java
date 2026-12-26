package com.oms.apiGateway.correlation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

class CorrelationIdWebFilterTests {

    private final CorrelationIdWebFilter filter = new CorrelationIdWebFilter();

    @Test
    void forwardsValidIdAndReappliesItBeforeResponseCommit() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/test").header(CorrelationIdContext.HEADER_NAME, "client-id-123").build());
        AtomicReference<String> downstreamId = new AtomicReference<>();

        filter.filter(exchange, downstreamExchange -> {
            downstreamId.set(downstreamExchange.getRequest().getHeaders()
                    .getFirst(CorrelationIdContext.HEADER_NAME));
            downstreamExchange.getResponse().getHeaders()
                    .set(CorrelationIdContext.HEADER_NAME, "downstream-id");
            return downstreamExchange.getResponse().setComplete();
        }).block();

        assertThat(downstreamId.get()).isEqualTo("client-id-123");
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIdContext.HEADER_NAME))
                .isEqualTo("client-id-123");
    }

    @Test
    void generatesUuidWhenHeaderIsMissingOrInvalid() {
        assertGeneratedId(MockServerHttpRequest.get("/missing").build());
        assertGeneratedId(MockServerHttpRequest.get("/invalid")
                .header(CorrelationIdContext.HEADER_NAME, "contains spaces").build());
    }

    @Test
    void generatesUuidWhenMultipleCorrelationHeadersAreProvided() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/duplicate")
                        .header(CorrelationIdContext.HEADER_NAME, "first", "second")
                        .build());
        AtomicReference<String> downstreamId = new AtomicReference<>();

        filter.filter(exchange, downstreamExchange -> {
            downstreamId.set(downstreamExchange.getRequest().getHeaders()
                    .getFirst(CorrelationIdContext.HEADER_NAME));
            return downstreamExchange.getResponse().setComplete();
        }).block();

        assertThat(UUID.fromString(downstreamId.get())).isNotNull();
    }

    private void assertGeneratedId(MockServerHttpRequest request) {
        ServerWebExchange exchange = MockServerWebExchange.from(request);
        AtomicReference<String> downstreamId = new AtomicReference<>();

        filter.filter(exchange, downstreamExchange -> {
            downstreamId.set(downstreamExchange.getRequest().getHeaders()
                    .getFirst(CorrelationIdContext.HEADER_NAME));
            return downstreamExchange.getResponse().setComplete();
        }).block();

        assertThat(UUID.fromString(downstreamId.get())).isNotNull();
        assertThat(exchange.getResponse().getHeaders().getFirst(CorrelationIdContext.HEADER_NAME))
                .isEqualTo(downstreamId.get());
    }
}
