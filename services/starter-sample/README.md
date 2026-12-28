# Starter sample

Minimal Spring Boot 4 service demonstrating shared defaults. Requires JDK 21; local token
generation additionally uses Python 3 and OpenSSL. Run commands from the
repository root. No database or external identity service is required.

## Build and test

```sh
./mvnw -pl services/starter-sample -am verify
./mvnw -pl services/starter-sample -am test
```

Tests cover sample authentication and parse both OpenAPI contracts with full
reference resolution. Starter tests exercise signed tokens, failure formats,
correlation propagation, health transitions, and configuration guards.

## Run and call from the local stack

```sh
./mvnw -pl services/starter-sample -am package
export SPRING_PROFILES_ACTIVE=local
export FMR_SERVICE_LOCAL_JWT_SECRET="$(openssl rand -hex 32)"
java -jar services/starter-sample/target/starter-sample-0.1.0-SNAPSHOT.jar
```

The service listens on port 8080 (`PORT` overrides it). The executable JAR is
written to `services/starter-sample/target/`; the shared starter is an ordinary
library JAR in `libs/fmr-service-starter/target/`. Set `spring.application.name`
and a distinct `PORT` for each new service. Other local-stack services can
call the exposed port and use the same ephemeral development key.

In another terminal, **securely copy the same exported key** from the server
terminal into `FMR_SERVICE_LOCAL_JWT_SECRET`. Then:

```sh
curl -i http://localhost:8080/actuator/health
curl -i http://localhost:8080/actuator/health/readiness
TOKEN="$(python3 services/starter-sample/scripts/local-token.py)"
curl -i -H "Authorization: Bearer $TOKEN" -H 'X-Correlation-ID: local-stack-123' \
  http://localhost:8080/api/principal
```

The principal response is `{"subject":"synthetic-developer"}` and echoes the
correlation header. Tokens expire after five minutes (plus validator clock
skew). Mint another with the script when needed. The script only emits a
local synthetic token; it does not call any authority.

To see both error formats:

```sh
curl -i http://localhost:8080/api/principal
curl -i http://localhost:8080/fhir/Patient
```

Both return 401 with `WWW-Authenticate: Bearer`; the first is
`application/problem+json`, the second an `application/fhir+json`
`OperationOutcome`. With a valid token, `/fhir/Patient` returns a FHIR 404
because this sample deliberately implements no FHIR domain API.

Without a key/profile the service still starts and exposes health, but all
protected requests fail closed. Never use the local profile/key in a deployed
environment. See the [starter](../../libs/fmr-service-starter/README.md) for
production verifier integration and supported overrides.

## API contract

[`openapi.yaml`](openapi.yaml) is the design-first source of truth. It references
shared starter health operations and error schemas rather than duplicating
them. Update implementation, contract, and tests together; run the test command
above to validate references. This is a new API with no prior compatibility
baseline. No successful FHIR operations are implemented, so there is no
CapabilityStatement or OperationDefinition.
