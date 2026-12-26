package com.oms.apiGateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import com.oms.apiGateway.correlation.CorrelationIdContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import(GatewayErrorHandlingIntegrationTests.StreamingFailureConfiguration.class)
class GatewayErrorHandlingIntegrationTests {

    private static final ConcurrentLinkedQueue<String> receivedCorrelationIds = new ConcurrentLinkedQueue<>();
    private static HttpServer upstream;

    @Autowired
    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void configureTestRoute(DynamicPropertyRegistry registry) {
        startUpstream();
        registry.add("spring.cloud.gateway.routes[0].id", () -> "correlation-test");
        registry.add("spring.cloud.gateway.routes[0].uri",
                () -> "http://127.0.0.1:" + upstream.getAddress().getPort());
        registry.add("spring.cloud.gateway.routes[0].predicates[0]", () -> "Path=/test/**");
        registry.add("spring.cloud.gateway.routes[1].id", () -> "missing-service-test");
        registry.add("spring.cloud.gateway.routes[1].uri", () -> "lb://missing-test-service");
        registry.add("spring.cloud.gateway.routes[1].predicates[0]", () -> "Path=/lb-missing/**");
        registry.add("spring.cloud.gateway.routes[2].id", () -> "connection-refused-test");
        registry.add("spring.cloud.gateway.routes[2].uri", () -> "http://127.0.0.1:1");
        registry.add("spring.cloud.gateway.routes[2].predicates[0]", () -> "Path=/connection-refused/**");
        registry.add("eureka.client.enabled", () -> "false");
    }

    @AfterAll
    static void stopUpstream() {
        if (upstream != null) {
            upstream.stop(0);
        }
    }

    @Test
    void preservesIdThroughSuccessfulResponseAndOverridesDownstreamValue() {
        EntityExchangeResult<String> result = webTestClient.get()
                .uri("/test/success")
                .header(CorrelationIdContext.HEADER_NAME, "client-request-123")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .isEqualTo("success")
                .returnResult();

        assertThat(receivedCorrelationIds).contains("client-request-123");
        assertThat(result.getResponseHeaders().getFirst(CorrelationIdContext.HEADER_NAME))
                .isEqualTo("client-request-123");
    }

    @Test
    void generatesAndForwardsAnIdWhenTheClientDoesNotProvideOne() {
        EntityExchangeResult<String> result = webTestClient.get()
                .uri("/test/success")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .isEqualTo("success")
                .returnResult();

        String responseId = result.getResponseHeaders().getFirst(CorrelationIdContext.HEADER_NAME);
        assertThat(UUID.fromString(responseId)).isNotNull();
        assertThat(receivedCorrelationIds).contains(responseId);
    }

    @Test
    void generatesAUuidForAnInvalidInboundId() {
        EntityExchangeResult<String> result = webTestClient.get()
                .uri("/test/success")
                .header(CorrelationIdContext.HEADER_NAME, "invalid value")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .isEqualTo("success")
                .returnResult();

        String responseId = result.getResponseHeaders().getFirst(CorrelationIdContext.HEADER_NAME);
        assertThat(UUID.fromString(responseId)).isNotNull();
        assertThat(receivedCorrelationIds).contains(responseId);
    }

    @Test
    void returnsTheSameIdInTheUnmatchedRouteErrorHeaderAndBody() {
        EntityExchangeResult<String> result = webTestClient.get()
                .uri("/not-a-gateway-route")
                .header(CorrelationIdContext.HEADER_NAME, "missing-route-456")
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().valueEquals(CorrelationIdContext.HEADER_NAME, "missing-route-456")
                .expectBody(String.class)
                .returnResult();

        assertThat(result.getResponseBody()).contains("\"errorCode\":\"ROUTE_NOT_FOUND\"");
        assertThat(result.getResponseBody()).contains("\"correlationId\":\"missing-route-456\"");
    }

    @Test
    void preservesDownstreamErrorStatusAndBodyButKeepsTheGatewayCorrelationId() {
        EntityExchangeResult<String> result = webTestClient.get()
                .uri("/test/downstream-error")
                .header(CorrelationIdContext.HEADER_NAME, "downstream-error-789")
                .exchange()
                .expectStatus().isEqualTo(502)
                .expectHeader().valueEquals(CorrelationIdContext.HEADER_NAME, "downstream-error-789")
                .expectBody(String.class)
                .isEqualTo("downstream-error")
                .returnResult();

        assertThat(result.getResponseHeaders().getFirst(CorrelationIdContext.HEADER_NAME))
                .isEqualTo("downstream-error-789");
    }

    @Test
    void returnsServiceUnavailableWhenNoLoadBalancedInstanceExists() {
        EntityExchangeResult<String> result = webTestClient.get()
                .uri("/lb-missing/check")
                .header(CorrelationIdContext.HEADER_NAME, "no-instance-202")
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().valueEquals(CorrelationIdContext.HEADER_NAME, "no-instance-202")
                .expectBody(String.class)
                .returnResult();

        assertThat(result.getResponseBody()).contains("\"errorCode\":\"SERVICE_UNAVAILABLE\"");
        assertThat(result.getResponseBody()).contains("\"correlationId\":\"no-instance-202\"");
    }

    @Test
    void returnsServiceUnavailableWhenAnUpstreamConnectionIsRefused() {
        EntityExchangeResult<String> result = webTestClient.get()
                .uri("/connection-refused/check")
                .header(CorrelationIdContext.HEADER_NAME, "connection-failure-303")
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().valueEquals(CorrelationIdContext.HEADER_NAME, "connection-failure-303")
                .expectBody(String.class)
                .returnResult();

        assertThat(result.getResponseBody()).contains("\"errorCode\":\"UPSTREAM_UNAVAILABLE\"");
        assertThat(result.getResponseBody()).doesNotContain("127.0.0.1");
    }

    @Test
    void isolatesCorrelationIdsAcrossConcurrentRequests() throws Exception {
        receivedCorrelationIds.clear();
        CompletableFuture<EntityExchangeResult<String>> first = CompletableFuture.supplyAsync(() ->
                successfulResponse("concurrent-id-1"));
        CompletableFuture<EntityExchangeResult<String>> second = CompletableFuture.supplyAsync(() ->
                successfulResponse("concurrent-id-2"));

        EntityExchangeResult<String> firstResult = first.get(10, TimeUnit.SECONDS);
        EntityExchangeResult<String> secondResult = second.get(10, TimeUnit.SECONDS);

        assertThat(firstResult.getResponseHeaders().getFirst(CorrelationIdContext.HEADER_NAME))
                .isEqualTo("concurrent-id-1");
        assertThat(secondResult.getResponseHeaders().getFirst(CorrelationIdContext.HEADER_NAME))
                .isEqualTo("concurrent-id-2");
        assertThat(receivedCorrelationIds).contains("concurrent-id-1", "concurrent-id-2");
    }

    @Test
    void doesNotRewriteAnAlreadyCommittedStreamingResponse() {
        var result = webTestClient.get()
                .uri("/test-committed-stream")
                .header(CorrelationIdContext.HEADER_NAME, "stream-request-101")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(CorrelationIdContext.HEADER_NAME, "stream-request-101")
                .returnResult(byte[].class);

        StepVerifier.create(result.getResponseBody())
                .expectNextCount(1)
                .expectError()
                .verify(Duration.ofSeconds(10));
    }

    private static void startUpstream() {
        try {
            upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            upstream.createContext("/", GatewayErrorHandlingIntegrationTests::handleUpstreamRequest);
            upstream.start();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start the local gateway test upstream", exception);
        }
    }

    private static void handleUpstreamRequest(HttpExchange exchange) throws IOException {
        receivedCorrelationIds.add(exchange.getRequestHeaders().getFirst(CorrelationIdContext.HEADER_NAME));
        exchange.getResponseHeaders().set(CorrelationIdContext.HEADER_NAME, "downstream-overridden-id");

        int status = exchange.getRequestURI().getPath().equals("/test/downstream-error") ? 502 : 200;
        String body = status == 502 ? "downstream-error" : "success";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream responseBody = exchange.getResponseBody()) {
            responseBody.write(bytes);
        }
    }

    private EntityExchangeResult<String> successfulResponse(String correlationId) {
        return webTestClient.get()
                .uri("/test/success")
                .header(CorrelationIdContext.HEADER_NAME, correlationId)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .isEqualTo("success")
                .returnResult();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class StreamingFailureConfiguration {

        @Bean
        RouterFunction<ServerResponse> streamingFailureRoute() {
            return RouterFunctions.route(
                    RequestPredicates.GET("/test-committed-stream"),
                    request -> {
                        Flux<String> body = Flux.concat(
                                Flux.just("partial"),
                                Mono.delay(Duration.ofMillis(100))
                                        .then(Mono.<String>error(new IllegalStateException("stream failed"))));
                        return ServerResponse.ok()
                                .contentType(MediaType.TEXT_EVENT_STREAM)
                                .body(body, String.class);
                    });
        }
    }
}
