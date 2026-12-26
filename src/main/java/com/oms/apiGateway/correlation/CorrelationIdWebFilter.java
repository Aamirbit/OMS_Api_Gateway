package com.oms.apiGateway.correlation;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdWebFilter implements WebFilter {

    private static final Logger log = LoggerFactory.getLogger(CorrelationIdWebFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String correlationId = resolveCorrelationId(exchange.getRequest().getHeaders());
        String requestPath = exchange.getRequest().getURI().getRawPath();
        exchange.getAttributes().put(CorrelationIdContext.EXCHANGE_ATTRIBUTE, correlationId);

        ServerWebExchange correlatedExchange = exchange.mutate()
                .request(request -> request.headers(headers ->
                        headers.set(CorrelationIdContext.HEADER_NAME, correlationId)))
                .build();

        correlatedExchange.getResponse().getHeaders().set(CorrelationIdContext.HEADER_NAME, correlationId);
        correlatedExchange.getResponse().beforeCommit(() -> Mono.fromRunnable(() ->
                correlatedExchange.getResponse().getHeaders()
                        .set(CorrelationIdContext.HEADER_NAME, correlationId)));

        return chain.filter(correlatedExchange)
                .doFinally(signal -> log.info(
                        "Gateway request completed correlationId={} method={} path={} status={} signal={}",
                        correlationId,
                        correlatedExchange.getRequest().getMethod(),
                        requestPath,
                        correlatedExchange.getResponse().getStatusCode(),
                        signal))
                .contextWrite(context -> context.put(CorrelationIdContext.REACTOR_CONTEXT_KEY, correlationId));
    }

    private String resolveCorrelationId(HttpHeaders headers) {
        List<String> values = headers.get(CorrelationIdContext.HEADER_NAME);
        if (values != null
                && values.size() == 1
                && CorrelationIdContext.isValid(values.get(0))) {
            return values.get(0);
        }
        return UUID.randomUUID().toString();
    }
}
