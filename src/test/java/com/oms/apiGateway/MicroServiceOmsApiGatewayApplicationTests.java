package com.oms.apiGateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

@SpringBootTest
class MicroServiceOmsApiGatewayApplicationTests {

    @Autowired
    private RouteLocator routeLocator;

    @Autowired
    private Environment environment;

    @Test
    void routesOnlyImplementedVersionedOrderAndPaymentOperations() {
        List<Route> routes = routeLocator.getRoutes().collectList().block();

        assertThat(routeFor(routes, HttpMethod.POST, "/api/v1/orders").getUri().toString())
                .isEqualTo("lb://microservice-oms-order");
        assertThat(routeFor(routes, HttpMethod.GET, "/api/v1/orders").getId())
                .isEqualTo("order-read");
        assertThat(routeFor(routes, HttpMethod.GET, "/api/v1/orders/42").getId())
                .isEqualTo("order-read");
        assertThat(routeFor(routes, HttpMethod.PUT, "/api/v1/orders/42").getId())
                .isEqualTo("order-update");
        assertThat(routeFor(routes, HttpMethod.DELETE, "/api/v1/orders/42").getId())
                .isEqualTo("order-delete");

        assertThat(routeFor(routes, HttpMethod.POST, "/api/v1/payments").getUri().toString())
                .isEqualTo("lb://microservice-oms-payment");
        assertThat(routeFor(routes, HttpMethod.GET, "/api/v1/payments/7").getId())
                .isEqualTo("payment-read");
        assertThat(routeFor(routes, HttpMethod.GET, "/api/v1/payments/order/42").getId())
                .isEqualTo("payment-read");
        assertThat(routeFor(routes, HttpMethod.GET, "/api/v1/payments/order/42/status").getId())
                .isEqualTo("payment-read");

        assertThat(routeFor(routes, HttpMethod.GET, "/api/orders/42")).isNull();
        assertThat(routeFor(routes, HttpMethod.GET, "/api/payments/7")).isNull();
    }

    @Test
    void rewritesVersionedPublicPathToExistingServicePath() {
        List<Route> routes = routeLocator.getRoutes().collectList().block();
        Route orderRoute = routeFor(routes, HttpMethod.GET, "/api/v1/orders/42");
        Route paymentRoute = routeFor(routes, HttpMethod.GET, "/api/v1/payments/order/42/status");

        assertThat(rewrittenPath(orderRoute, HttpMethod.GET, "/api/v1/orders/42"))
                .isEqualTo("/api/orders/42");
        assertThat(rewrittenPath(paymentRoute, HttpMethod.GET, "/api/v1/payments/order/42/status"))
                .isEqualTo("/api/payments/order/42/status");
    }

    @Test
    void doesNotExposePaymentStatusMutationOrManagementEndpoints() {
        List<Route> routes = routeLocator.getRoutes().collectList().block();

        assertThat(routeFor(routes, HttpMethod.PUT, "/api/v1/payments/7/status")).isNull();
        assertThat(routeFor(routes, HttpMethod.PUT, "/api/payments/7/status")).isNull();
        assertThat(routeFor(routes, HttpMethod.GET, "/actuator/health")).isNull();
        assertThat(environment.getProperty("management.server.port"))
                .isNotEqualTo(environment.getProperty("server.port"));
        assertThat(environment.getProperty("management.endpoints.web.exposure.include"))
                .isEqualTo("health");
    }

    private Route routeFor(List<Route> routes, HttpMethod method, String path) {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(method, path).build());

        return routes.stream()
                .filter(route -> Boolean.TRUE.equals(Mono.from(route.getPredicate().apply(exchange)).block()))
                .findFirst()
                .orElse(null);
    }

    private String rewrittenPath(Route route, HttpMethod method, String path) {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(method, path).build());
        AtomicReference<String> result = new AtomicReference<>();

        applyFilters(route.getFilters(), 0, exchange, result).block();
        return result.get();
    }

    private Mono<Void> applyFilters(
            List<GatewayFilter> filters,
            int index,
            ServerWebExchange exchange,
            AtomicReference<String> result) {
        if (index == filters.size()) {
            result.set(exchange.getRequest().getURI().getRawPath());
            return Mono.empty();
        }

        return filters.get(index).filter(
                exchange,
                nextExchange -> applyFilters(filters, index + 1, nextExchange, result));
    }
}
