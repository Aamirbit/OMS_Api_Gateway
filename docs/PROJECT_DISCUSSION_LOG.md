# OMS API Gateway - Project Discussion and Design Log

| Document item | Value |
|---|---|
| Repository | `Aamirbit/OMS_Api_Gateway` |
| Project | OMS API Gateway |
| Branch | `Local_MYPC` |
| Initial commit | `04d4e2f - Intial commit` |
| Document purpose | Record implemented changes, design decisions, open questions, and future plans |
| Last updated | 2026-12-26 |

## 1. Design and discussion conventions

This document is the project-level source of truth for implementation planning and design discussions.

1. Record each proposed change before implementation.
2. Discuss the proposal and capture the agreed scope.
3. Apply repository changes only after explicit approval.
4. Add finalized decisions and implementation results to this document.
5. Use one dated section per completed or approved discussion topic.

### 1.1 Manual log triggers

The repository log is updated only by an explicit manual trigger.

- `Log the discussion`
  - Adds the latest discussed topic to this document.
  - Appends a dated discussion entry under the relevant project section.
  - Preserves previous entries and does not replace them.
- `Edit the latest discussed part and make the changes in doc as according wherever it is required`
  - Updates the latest discussed topic with finalized decisions and implementation details.
  - Changes only sections affected by the finalized outcome.
  - Preserves earlier entries and adds a supersession note when a finalized decision changes previous text.

Ordinary planning, review, or chat messages do not change this document. A new trigger is required for each logging or editing operation.

### 1.2 Reusable discussion entry format

Use the following structure for each newly logged topic:

```markdown
### YYYY-MM-DD - Topic name

**Status:** Proposed | Discussed | Approved | Finalized | Deferred | Superseded

**Discussion**
- Summary of the topic and the options considered.
- User decisions and constraints.

**Affected files**
- `path/to/file`

**Finalized decisions**
- Decision and rationale.

**Implementation**
- Resulting repository changes, or "No repository changes".

**Verification**
- Verification performed or remaining checks.
```

## 2. Current architecture summary

The repository is a Spring Boot 3.2 API Gateway application using Java 17.

- Public API traffic is routed through port `9019`.
- Actuator traffic is isolated on port `9020` by default.
- Eureka service discovery is configured at `http://localhost:9016/eureka`.
- Order requests are load-balanced to `microservice-oms-order`.
- Payment requests are load-balanced to `microservice-oms-payment`.
- Public versioned paths are rewritten to the service paths expected internally.

## 3. Implemented changes

### 3.1 Application entry point

**File changed**

- `src/main/java/com/oms/apiGateway/MicroServiceOmsApiGatewayApplication.java`

**Change**

- Added the Spring Boot application entry point.
- Enabled Spring Boot auto-configuration with `@SpringBootApplication`.
- Started the application through `SpringApplication.run(...)`.

**Design result**

- The API Gateway is a runnable Spring Boot application.

### 3.2 Maven dependencies and build configuration

**File changed**

- `pom.xml`

**Change**

- Configured Java 17.
- Configured Spring Boot parent version `3.2.0`.
- Added the project artifact `api-gateway` with version `0.0.1-SNAPSHOT`.
- Imported the internal BOM `com.oms.bom:bom:0.0.1-SNAPSHOT`.
- Added Spring WebFlux.
- Added Spring Cloud Gateway.
- Added the Eureka client.
- Added Lombok.
- Added Spring Boot test support.
- Added Reactor test support.
- Added Spring Boot Actuator.
- Configured the Spring Boot Maven plugin.

**Design result**

- The project has the dependencies needed for reactive gateway routing, service discovery, health monitoring, and testing.

### 3.3 Gateway, service discovery, and management configuration

**File changed**

- `src/main/resources/application.yml`

**Change**

- Set the application name to `microservice-oms-apigateway`.
- Set the gateway port to `9019`.
- Configured Eureka at `http://localhost:9016/eureka`.
- Configured a separate management port using `MANAGEMENT_SERVER_PORT`, with `9020` as the default.
- Limited Actuator web endpoint exposure to `health`.
- Added order routes for create, read, update, and delete operations.
- Added payment routes for create and read operations.
- Added `StripPrefix=2` and `PrefixPath=/api` filters to rewrite public versioned paths.

**Order route mapping**

| Public operation | Public path | Downstream service | Downstream rewrite |
|---|---|---|---|
| Create | `POST /api/v1/orders` | `microservice-oms-order` | `/api/orders` |
| Read | `GET /api/v1/orders` | `microservice-oms-order` | `/api/orders` |
| Read one | `GET /api/v1/orders/{id}` | `microservice-oms-order` | `/api/orders/{id}` |
| Update | `PUT /api/v1/orders/{id}` | `microservice-oms-order` | `/api/orders/{id}` |
| Delete | `DELETE /api/v1/orders/{id}` | `microservice-oms-order` | `/api/orders/{id}` |

**Payment route mapping**

| Public operation | Public path | Downstream service | Downstream rewrite |
|---|---|---|---|
| Create | `POST /api/v1/payments` | `microservice-oms-payment` | `/api/payments` |
| Read one | `GET /api/v1/payments/{paymentId}` | `microservice-oms-payment` | `/api/payments/{paymentId}` |
| Read by order | `GET /api/v1/payments/order/{orderId}` | `microservice-oms-payment` | `/api/payments/order/{orderId}` |
| Read status | `GET /api/v1/payments/order/{orderId}/status` | `microservice-oms-payment` | `/api/payments/order/{orderId}/status` |

**Design result**

- Implemented routes expose only the order and payment operations currently defined in the gateway configuration.
- Load balancing is performed through Eureka service names.
- Public `/api/v1` paths are converted to `/api` before reaching downstream services.

### 3.4 Application properties

**File changed**

- `src/main/resources/application.properties`

**Change**

- Kept the file present but left the application name declaration commented out.
- YAML remains the active configuration source for the application name and routes.

**Design result**

- Gateway configuration is centralized in `application.yml`.

### 3.5 Route and configuration tests

**File changed**

- `src/test/java/com/oms/apiGateway/MicroServiceOmsApiGatewayApplicationTests.java`

**Change**

- Added a Spring Boot route-locator test.
- Verified that order POST, GET, PUT, and DELETE operations route to `microservice-oms-order`.
- Verified that payment POST and GET operations route to `microservice-oms-payment`.
- Verified public versioned paths are rewritten to `/api/...`.
- Verified unversioned public routes are not registered.
- Verified payment status mutation routes are not registered.
- Verified `/actuator/health` is not exposed as a gateway route.
- Verified gateway and management ports are separate.
- Verified Actuator exposure is limited to `health`.

**Design result**

- The tests encode the currently allowed public API surface and prevent accidental exposure of unsupported routes.

### 3.6 Generated build output

**Directory/contents**

- `target/`

**Change**

- Generated the API Gateway JAR and build metadata by running the Maven build.
- Generated compiled classes, test classes, Surefire reports, Maven status files, and Maven archive metadata.

**Design result**

- `target/` contains build and test outputs rather than handwritten source implementation.
- Generated output should remain outside normal source-control changes unless the repository intentionally tracks it.

## 4. API exposure decisions

| Decision | Rationale |
|---|---|
| Use `/api/v1` as the public API prefix | Provides explicit API versioning for clients |
| Forward order routes to `microservice-oms-order` | Separates order behavior behind Eureka service discovery |
| Forward payment routes to `microservice-oms-payment` | Separates payment behavior behind Eureka service discovery |
| Rewrite to `/api/...` downstream | Matches the existing downstream service paths |
| Exclude unversioned order and payment routes | Prevents duplicate public API paths |
| Exclude payment status mutation route | The tested mutation operation is not currently implemented or exposed |
| Separate management port from gateway port | Keeps operational endpoints separate from public traffic |
| Expose only `health` through Actuator | Reduces unintended operational endpoint exposure |

## 5. Configuration reference

| Setting | Value | File |
|---|---|---|
| Application name | `microservice-oms-apigateway` | `src/main/resources/application.yml` |
| Gateway port | `9019` | `src/main/resources/application.yml` |
| Management port | `${MANAGEMENT_SERVER_PORT:9020}` | `src/main/resources/application.yml` |
| Eureka default zone | `http://localhost:9016/eureka` | `src/main/resources/application.yml` |
| Exposed management endpoint | `health` | `src/main/resources/application.yml` |
| Java version | `17` | `pom.xml` |
| Spring Boot version | `3.2.0` | `pom.xml` |

## 6. Discussion log

### 2026-12-26 - Manual discussion log workflow

**Status:** Approved

**Discussion**

- The discussion log should be updated only through explicit manual trigger prompts.
- Ordinary planning chat should remain outside the document until the user sends `Log the discussion`.
- Finalized changes to the latest topic should be applied only after the user sends `Edit the latest discussed part and make the changes in doc as according wherever it is required`.
- Previous discussion entries must remain intact.
- A finalized decision that supersedes earlier text should be recorded through an explicit supersession note.

**Affected files**

- `docs/PROJECT_DISCUSSION_LOG.md`

**Finalized decisions**

- Use a document-only workflow without scripts or VS Code automation files.
- Log new topics as append-only dated entries.
- Preserve history and update only affected sections when the latest topic is finalized.

**Implementation**

- Added manual trigger instructions and a reusable discussion-entry format to the design log.
- No application source, test, configuration, or build file was changed.

### 2026-12-26 - Initial project review

**Status:** Documented

**Discussion**

- Reviewed the current source, configuration, tests, build output, and repository status.
- No uncommitted source changes were present before this log was created.
- Summarized the existing gateway behavior and route exposure.

**Files reviewed**

- `pom.xml`
- `src/main/java/com/oms/apiGateway/MicroServiceOmsApiGatewayApplication.java`
- `src/main/resources/application.properties`
- `src/main/resources/application.yml`
- `src/test/java/com/oms/apiGateway/MicroServiceOmsApiGatewayApplicationTests.java`

**Files updated by this entry**

- `docs/PROJECT_DISCUSSION_LOG.md`

### 2026-12-26 - Manual discussion log maintenance automation

**Status:** Finalized

**Discussion**

- Options considered:
  - Automatic updates during planning or chat.
  - Repository-only automation triggered manually.
  - A manual Copilot automation that runs only when explicitly invoked.
- The user decided that the discussion log must be updated only through explicit manual triggers.
- The latest topic was configured as a manual automation named `Maintain OMS Discussion Log`.
- The automation is for the OMS repository workspace and uses the local Agent Host.
- The automation prompt must append the latest planning topic, preserve earlier entries, limit repository changes to `docs/PROJECT_DISCUSSION_LOG.md`, and verify the final Git state.

**Affected files**

- `docs/PROJECT_DISCUSSION_LOG.md`
- No application source, test, configuration, or build file was changed.

**Finalized decisions**

- Use manual execution only; do not schedule or automatically run the automation during ordinary planning or discussion.
- Keep repository edits document-only.
- Preserve all prior discussion history and append one dated, structured entry per logged topic.
- Use one of `Proposed`, `Discussed`, `Approved`, or `Finalized` as the entry status based on the topic outcome.
- Verify readability, earlier-entry preservation, and Git scope after each logging operation.

**Rationale**

- Manual triggering prevents ordinary planning messages from changing project history.
- A repository-scoped automation provides a repeatable logging workflow without introducing scripts or application changes.
- Keeping the automation manual gives the user explicit control over when the latest planning topic becomes part of the permanent design log.

**Implementation**

- Created the `Maintain OMS Discussion Log` automation through the local Agent Host.
- Configured manual-only execution for the OMS repository workspace.
- Recorded the automation prompt and repository constraints.
- The automation is currently disabled/not scheduled and can be run manually as configured.
- No repository file was changed while creating the automation configuration.

**Verification**

- Verified the automation settings:
  - Manual schedule.
  - Local Agent Host execution.
  - OMS repository workspace destination.
- Verified the repository discussion log remains structured and append-only.
- Remaining verification: run the automation and confirm it appends the latest approved topic with no application or build-file changes.

## 7. Proposed changes

No proposed implementation is currently approved.

New proposals should be added here with:

- Problem statement
- Scope
- Affected file names
- Design options
- Risks
- Acceptance criteria
- Approval status

## 8. Approved and pending decisions

| Topic | Status | Notes |
|---|---|---|
| Future plans | Proposed convention | Draft and discuss plans in this document before repository edits |
| Code changes | Pending approval | No code change should be applied until the user approves the specific proposal |
| Dependency updates | Pending | Not proposed |
| Authentication and authorization | Pending | Not currently present in the reviewed configuration |
| Additional route domains | Pending | Requires an approved design and downstream contract |
