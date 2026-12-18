# FMR service starter

Shared defaults for **servlet Spring MVC services** on Java 21 / Spring Boot
4.0.10. This is a regular library JAR, not an executable application. It uses
Boot 4's modular MVC, blocking HTTP client, security, and Actuator starters,
with Jackson 3 for application JSON.

## Classes explained simply

Think of the starter as a **team that handles the plumbing** so each service
can focus on its actual job.

| Class | Job |
| --- | --- |
| `FmrEnvironmentPostProcessor` | **Sets the default switches before startup.** Turns on JSON logging and health/readiness endpoints, and hides detailed health information. A service can override these defaults. |
| `FmrServiceProperties` | **Holds the settings.** Remembers which URL prefix counts as FHIR, normally `/fhir`, and the optional local development signing key. Rejects an invalid FHIR prefix. |
| `FmrServiceAutoConfiguration` | **Assembles the team.** Registers the helpers, configures authentication, makes health checks public, and carries logging context into background work. This makes the starter work automatically. |
| `CorrelationIdFilter` | **Puts a tracking sticker on incoming requests.** Keeps a valid incoming correlation ID or creates one, makes it available to logs, and includes it in the response. Cleans up afterward so another request does not inherit the sticker. |
| `CorrelationIdInterceptor` | **Copies the tracking sticker onto outgoing requests.** When this service calls another service through a configured HTTP client, it sends the same correlation ID. |
| `FmrErrorResponses` | **Writes the error report.** Produces an `OperationOutcome` for FHIR URLs and `problem+json` elsewhere. Server-error responses do not expose exception messages. |
| `FmrExceptionHandler` | **Catches problems while handling a request.** Logs the failure, uses the appropriate HTTP status, and asks `FmrErrorResponses` to write the response. |
| `FmrErrorController` | **Handles the web server's error fallback.** If the servlet container routes a failure to `/error`, it uses the same error writer rather than returning a different-looking error page. |

Inside `FmrServiceAutoConfiguration`, the tiny `LocalKeyGuard` class acts as a
"safety check passed" ticket. The configuration checks that a development key
is only enabled when `local` is the sole active profile before creating that
ticket.

Two important things do not have their own custom class: **Spring Boot supplies
the health endpoints**, and **Spring Security supplies the local JWT verifier**.
The starter connects and configures them. Without a local key or a
service-provided verifier, the starter's verification stub rejects every token.

## Consume and build

Include a service in the root `pom.xml`, inherit the repository parent, and add:

```xml
<dependencies>
  <dependency>
    <groupId>gov.cms.madie.fhir</groupId>
    <artifactId>fmr-service-starter</artifactId>
    <version>${project.version}</version>
  </dependency>
</dependencies>
<build>
  <plugins>
    <plugin>
      <groupId>org.springframework.boot</groupId>
      <artifactId>spring-boot-maven-plugin</artifactId>
    </plugin>
  </plugins>
</build>
```

An ordinary `@SpringBootApplication` activates the starter via Boot's
auto-configuration imports; services do not component-scan the library.
Run from the repository root with JDK 21:

```sh
./mvnw -pl libs/fmr-service-starter -am verify
./mvnw -pl libs/fmr-service-starter -am test
./mvnw -pl services/starter-sample -am test
```

The last command also validates both [shared](openapi.yaml) and
[sample](../../services/starter-sample/openapi.yaml) design-first OpenAPI
contracts, including external references, using Swagger Parser. These are the
canonical contracts, not generated output. There is no previous published
contract to compare against.

## Acceptance coverage

The starter's tests cover these behaviors without service-defined filters,
security chains, exception handlers, health configuration, or HTTP client
customizers:

| Acceptance criterion | Tests |
| --- | --- |
| Incoming IDs reach downstream HTTP calls and structured logs | `StarterHttpTest.propagatesIncomingCorrelationThroughAutoConfiguredHttpClientsWithoutServiceWiring`, `writesStructuredLogsWithTheRequestCorrelationId` |
| FHIR and non-FHIR errors preserve and log the ID with the correct response format | `StarterHttpTest.rendersAndLogsUnexpectedFailuresWithTheRequestCorrelationId` |
| Health and readiness are automatically public and reflect availability | `StarterHttpTest.exposesHealthAndReadinessWithoutAuthenticationAndTracksReadinessState` |
| A development-signed token works only locally | `StarterConfigurationTest.acceptsTheSameDevelopmentSignedTokenLocallyButRejectsItOutsideLocal`, `StarterHttpTest.authenticatesLocallySignedPrincipalTokens` |

The token test uses the same signed token against local, default, production,
and test-profile verifiers. Non-local contexts omit the development key and
reject the token; configuring that key outside exclusively `local` is separately
verified to fail startup by `refusesDevelopmentKeysOutsideAnExclusivelyLocalProfile`.

## Operational behavior

| Concern | Default |
| --- | --- |
| Logging | ECS JSON on stdout using Boot's structured encoder, with the startup banner disabled; set `spring.application.name` in each service. |
| Correlation | Accept a single `X-Correlation-ID` of 1–64 ASCII letters, digits, `.`, `_`, or `-`; generate a UUID for missing/invalid IDs. Echo the ID in the response and log it as MDC `correlationId`. |
| Outbound HTTP | Propagate the current MDC ID through Boot-injected `RestClient.Builder` and `RestTemplateBuilder` clients. Directly constructed clients are not customized. Tokens are **not** forwarded. |
| Async work | Preserve/restore MDC through Boot's task executor and MVC async dispatch. Custom executors, user-defined task decorators, reactive pipelines, and raw threads must handle their own context propagation. |
| Health | Public `/actuator/health`, `/actuator/health/liveness`, and `/actuator/health/readiness`; only health is exposed over HTTP, with no component details. |
| Readiness | Spring Boot `readinessState`; returns 503 while refusing traffic. Dependency checks are opt-in via `management.endpoint.health.group.readiness.include`. |
| Authentication | Stateless bearer JWTs for everything except health and internal error dispatch. No login page, HTTP Basic, session, or token issuance endpoint. CSRF is disabled for this bearer-only API. |

Operational properties are low-priority defaults: normal application
configuration wins. Keep health details private and sensitive Actuator
endpoints unexposed. The starter does not configure CORS; services/local
gateways must define an explicit allowed-origin policy when needed.

## Errors

Requests to `/fhir` and its descendants receive an R4 (4.0.1)
`OperationOutcome` with `application/fhir+json`. Other request errors use RFC
9457 `application/problem+json`, including HTTP status, detail, request path,
and correlation ID. For 4xx MVC errors, the detail from Spring's `ProblemDetail`
is preserved; validation failures also include an `errors` array with each
field and message. Exceptions annotated with `@ResponseStatus` use the
annotated status, and use the annotation reason as the detail only for 4xx.
Downstream connection failures map to 503, timeouts to 504, and downstream 5xx
responses to 502. 5xx responses retain a generic detail and never expose
exception messages. Security failures, MVC failures (including malformed JSON,
missing parameters, unsupported methods, and missing routes), and servlet error
dispatch use the same format rules. Existing HTTP error status and protocol
headers such as `Allow` are preserved. Exception messages and stack traces are
logged server-side. Health responses retain Actuator's native health
representation, including on 503.

Configure another FHIR route prefix with `fmr.service.fhir-base-path=/r4`
(absolute path, no trailing slash; classification ignores the context path).
The `Accept` header does not select error format. Reference the reusable error
responses in each service's OpenAPI contract. Domain validation and successful
FHIR resources remain the service's responsibility. The starter does not
implement a FHIR endpoint, CapabilityStatement, or OperationDefinition.

## Principal-token verification stub

The default `JwtDecoder` rejects **all tokens** and logs a startup warning.
This intentionally allows health checks while failing closed on protected
requests. It is not a production identity integration.

Services must provide their own `JwtDecoder` bean to replace the stub, with
signature, algorithm, issuer, audience, required subject/expiry, and time
validation appropriate to their principal-token authority. Merely configuring
`spring.security.oauth2.resourceserver.jwt.*` does **not** replace the stub.
The JWT `sub` is the principal name; Spring Security maps `scope`/`scp` to
`SCOPE_` authorities. Service-specific authorization remains in the service.
A service may replace the default `SecurityFilterChain` but is then responsible
for equivalent health access, error formatting, and authentication rules.

For **local development only**, set both:

```sh
export SPRING_PROFILES_ACTIVE=local
export FMR_SERVICE_LOCAL_JWT_SECRET="$(openssl rand -hex 32)"
```

The local verifier accepts only HS256 JWTs signed using the raw UTF-8 bytes of
that variable, with issuer `fmr-local`, audience containing `fmr-services`,
a nonblank `sub`, and a required `exp`. It validates `exp` and `nbf` using
Spring Security's default 60-second clock skew. The key must be at least
32 UTF-8 bytes. Share the ephemeral key only among services in your local
stack. Do not commit keys, tokens, or environment files.

Configuring any local key when `local` is not the **only explicitly active
profile** fails startup, even if a service supplies its own decoder. A short
key also fails startup with the built-in decoder. Deployment manifests must
never activate `local` or supply this property. There is no bundled key or
automatic development-mode fallback.

See the [sample](../../services/starter-sample/README.md) for executable local
requests. This starter is not a production-ready token authority.
