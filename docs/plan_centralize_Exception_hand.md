# Plan: Reactive Gateway Centralized Exception Handling

## Problem and proposed approach
Implement a single, reactive-compatible error boundary for the Spring Cloud Gateway that returns a stable, sanitized JSON contract for gateway-generated failures without disturbing existing route matching, load balancing, or filters. Use Spring WebFlux's `ErrorWebExceptionHandler` / Spring Boot `AbstractErrorWebExceptionHandler` path rather than MVC `@ControllerAdvice`. Keep implementation compatible with Spring Boot 3.2.0 and the Spring Cloud versions managed by the existing internal BOM.

## Codebase findings
- `pom.xml` already includes `spring-boot-starter-webflux`, `spring-cloud-starter-gateway`, Actuator, Spring Boot tests, and Reactor Test. Routing and error handling need no new dependency; reactive logging-context support must be checked before implementation.
- `src/main/resources/application.yml` declares `lb://` order/payment routes with `StripPrefix` and `PrefixPath`; no gateway response timeout is currently configured.
- The application has a single `@SpringBootApplication` entry point; no existing error-handling package or handler was found in the reviewed project structure.
- `src/test/java/com/oms/apiGateway/MicroServiceOmsApiGatewayApplicationTests.java` currently verifies route matching, path rewriting, route exposure, and management settings, but not runtime error responses.
- The project discussion document currently exists, but this plan-only request does not authorize modifying it or any repository file.

## Proposed architecture and error flow
1. A reactive `CorrelationIdWebFilter` runs for every incoming request before route matching, including requests that later fail or do not match a route. It resolves the correlation ID before invoking the remaining reactive filter chain.
2. The filter reads `X-Correlation-ID`. Preserve a valid single value; if missing or invalid, generate a UUID. Proposed validation: exactly one nonblank value, at most 128 characters, and no control characters; preserve accepted values exactly.
3. Store the resolved ID in exchange attributes and Reactor Context. Mutate the incoming request to contain exactly that `X-Correlation-ID` before Gateway routing, so Order and Payment downstream requests receive it.
4. Before invoking the remaining chain, set `X-Correlation-ID` on the shared `ServerHttpResponse`. Register a `beforeCommit` callback to reapply the resolved canonical ID immediately before headers are committed, preventing a downstream response from replacing it.
5. Successful Gateway responses and the custom `ErrorWebExceptionHandler` use the same resolved ID. The error handler may set the response header as a defensive fallback only when the response is not already committed; it must not attempt to mutate committed headers.
6. For an exception escaping the reactive chain before response commitment, a highest-appropriate-priority `ErrorWebExceptionHandler` (prefer Boot's `AbstractErrorWebExceptionHandler`) classifies known gateway/network failures and writes the common response reactively with configured codecs. The error body uses the same ID resolved at ingress.
7. If a streaming response has already committed and then fails, do not try to replace its headers or body with an error envelope. Log the failure with the same correlation ID; already-sent response headers include the ID set before commitment.
8. Make the same ID available in gateway logs using reactive-safe context-to-MDC/log-field propagation. Do not set a thread-local MDC value once at filter entry and assume it survives reactive thread changes. Include the ID as a structured field in gateway request/error logs, and ensure the logging pattern renders the MDC field where applicable.
9. Resolve the public request path using Gateway's original-request URL attribute when set, falling back to the current raw path.
10. Use a small classifier to map known exception types and nested causes into a stable status, error code, and safe public message; log diagnostic details server-side without returning exception text or stack traces.
11. Unmatched route handling is explicitly checked: WebFlux can raise a not-found error when no handler matches; ensure it is formatted as `404 ROUTE_NOT_FOUND`, not a generic 500.
12. Preserve downstream HTTP status and body unchanged. Transport, discovery, timeout, and gateway processing failures are gateway-generated and use the common envelope, correlation ID, and response header when the response is not already committed.

## Recommended status and code mapping
| Failure | HTTP status | Suggested code |
|---|---:|---|
| Unmatched route | 404 | `ROUTE_NOT_FOUND` |
| Missing service / no available Eureka instances | 503 | `SERVICE_UNAVAILABLE` |
| Connection refused / downstream unreachable | 503 | `UPSTREAM_UNAVAILABLE` |
| Downstream request timeout | 504 | `GATEWAY_TIMEOUT` |
| Other unexpected gateway exception | 500 | `INTERNAL_GATEWAY_ERROR` |

Known exception categories must be determined from actual Spring Cloud Gateway / LoadBalancer / Reactor Netty exception types available in the resolved version; nested causes should be examined without leaking them to clients.

## Error response design
Proposed immutable response record fields:
- `timestamp`: UTC ISO-8601 instant
- `status`: numeric HTTP status
- `errorCode`: stable machine-readable value
- `message`: generic safe description
- `path`: original public request path (no query string)
- `correlationId`: validated inbound `X-Correlation-ID`, or a generated UUID if absent or invalid

Example:
```json
{
  "timestamp": "2026-12-27T01:25:00Z",
  "status": 503,
  "errorCode": "SERVICE_UNAVAILABLE",
  "message": "The requested service is temporarily unavailable.",
  "path": "/api/v1/orders/42",
  "correlationId": "a1b2c3d4"
}
```

## Recommended classes and responsibilities
- `error/GatewayErrorResponse`: immutable public JSON response contract.
- `error/GatewayErrorCode` (or equivalent typed mapping): stable codes and safe messages/statuses.
- `error/GatewayExceptionClassifier`: recognizes route-not-found, load-balancer no-instance, connect/network, timeout, and fallback failures based on actual dependency types; never exposes raw exception messages.
- `correlation/CorrelationIdWebFilter`: validates or generates the ID on every request before Gateway routing; puts it in exchange attributes/Reactor Context; mutates request headers before routing; sets the shared response header before invoking the remaining chain; registers a `beforeCommit` callback that reapplies the canonical ID; and exposes it to request lifecycle logs.
- `correlation/CorrelationIdContext` (or a small shared helper): provides the canonical exchange-attribute/context key and safe extraction for error/logging code.
- `error/GatewayExceptionHandler`: reactive global `ErrorWebExceptionHandler` using Boot's supported reactive error handler abstraction/codecs; writes response only if not committed, retains the original request path, and reads the ingress-resolved correlation ID. It sets the correlation header only as a pre-commit defensive fallback; committed failures are logged with the ID without attempting to rewrite the response.
- Reactive logging bridge: makes the ID available to gateway logs through Reactor Context and reactive-safe MDC/log fields. Verify Micrometer context-propagation support already available before considering a small dependency or logging configuration change.
- Focused tests alongside these classes plus additions to the existing Spring Boot integration test file.

## Configuration and dependency changes
- No route, Eureka, or Actuator configuration changes are proposed.
- Check whether the existing dependency graph supports reactive MDC/context propagation; only add a minimal compatible logging/context-propagation dependency if necessary and approved. Do not add a tracing stack solely for correlation IDs.
- Add only the logging-pattern/configuration change required to render the correlation ID in gateway logs; no gateway timeout setting is planned.
- Existing `pom.xml` has an imported private/internal BOM. Verify its resolved Spring Cloud version/API before implementation; do not override versions independently.

## Implementation sequence
1. Verify exact exception classes, reactive error-handler APIs, and available context-propagation/logging support against resolved dependency versions.
2. Add the correlation ID resolver and ingress `WebFilter`, preserving valid values and generating a UUID for missing/invalid values.
3. Add tests proving ID consistency across request header, downstream Order/Payment request, successful response header, error response header/body, and unmatched-route response. Add a downstream test response that deliberately returns a different ID and verify the Gateway's canonical ID wins.
4. Add the response model and exception classification logic.
5. Add the ordered reactive global handler with sanitized JSON serialization, public-path resolution, and the same ingress-resolved correlation ID.
6. Add reactive-safe correlation ID logging and only the minimal logging configuration/dependency required.
7. Add focused unit tests for classification, safe message/status mapping, nested causes, validation, generated UUIDs, and concurrent-request isolation.
8. Add WebFlux integration tests for unknown route, no service instance, connection failure/timeout where reliably simulated, unchanged downstream HTTP error behavior, and an already-committed streaming response failure that is not rewritten as an error envelope.
9. Run focused Maven tests and confirm existing routing/path-rewrite tests still pass.

## Test strategy
- Unit tests: each mapping; nested `ConnectException` and timeout causes; unknown exception fallback; no raw exception detail in response; inbound correlation ID validation, UUID generation, consistency, and path correctness.
- Integration tests with `WebTestClient`: valid inbound ID is preserved; missing/invalid ID yields a UUID; the exact resolved value reaches an Order/Payment test upstream and is returned in the response header for successful and failed calls.
- Verify successful responses include `X-Correlation-ID`, and a downstream service that returns a conflicting `X-Correlation-ID` cannot override the Gateway-resolved value.
- Verify the error response body, response header, exchange context, and gateway error log all use the same ID; verify unmatched routes also return the ID header/body.
- Verify an error after a streaming response has committed does not attempt to replace the committed status, headers, or body with a new error envelope, and that the failure is logged with the same correlation ID.
- Include concurrent requests with different IDs to detect reactive-context or MDC leakage across requests, and confirm the ID appears in the gateway's request lifecycle and error logs.
- Integration tests with `WebTestClient`: unknown route returns the envelope and 404; routed request with unavailable instance or failed local upstream yields the defined 503/504 envelope.
- Verify normal successful routing, existing route filters, and downstream HTTP status/body behavior remain unchanged.
- Avoid adding a production dependency just for testing. Prefer existing test stack and test-only local upstream/mock load-balancer setup; add test tooling only if those prove insufficient.

## Technical challenges and trade-offs
- Boot and Spring Cloud versions are mediated by an internal BOM; error-handler signatures and exception classes must be confirmed against resolved dependencies.
- No matching route may be represented as an error by WebFlux rather than as a thrown Gateway exception; handler integration tests must confirm 404 behavior.
- Load-balancer no-instance, DNS/connect failures, Netty connect/read timeouts, and generic downstream 5xx responses have different semantics and must not be collapsed incorrectly.
- Replacing the default Boot error handler requires careful order/auto-configuration interaction so errors are formatted once and are not swallowed.
- Normalizing downstream application 4xx/5xx into a gateway error schema improves uniformity but can break downstream API contracts; preserving downstream responses is recommended by default.
- A gateway timeout response requires an actual configured/enforced timeout; mapping timeout exceptions alone does not create a timeout policy.
- The correlation ID source is not currently configured; reflecting arbitrary unvalidated headers can create unsafe or oversized values, so input validation and a bounded length are required.
- Reactor execution can move across threads; naive MDC set/clear code may lose the ID or leak it between requests. Use Reactor Context as the source of truth and verify the chosen logging bridge with concurrent requests.
- Response headers must be attached before commitment and survive both Gateway's normal response flow and Boot's reactive error handler.
- `beforeCommit` must be registered before invoking the downstream chain; if the response commits before an exception, the handler must recognize that it cannot replace the committed response and only log.
- Existing logging configuration has not yet been inspected for MDC support; verify the resolved logging stack and current output pattern before choosing the smallest logging change.

## Confirmed decisions and remaining clarification
- Downstream HTTP non-2xx responses: preserve their status and body unchanged.
- Correlation ID: every request gets a validated inbound `X-Correlation-ID` or a generated UUID; the resolved value is forwarded downstream, returned in the response header on success and failure, included in gateway logs, and used in the error JSON body.
- Timeout: defer a global response-timeout value; no timeout configuration is added. Any timeout raised by an existing or later-approved timeout policy maps to 504.

## Repository changes
None. This is a planning-only request; implementation must wait for approval.

## Todos
- Finalize the implementation plan and request approval.
- Implement reactive error model, classifier, and handler after approval.
- Add focused unit and integration tests after approval.
- Verify compatibility and existing gateway behavior after implementation.
