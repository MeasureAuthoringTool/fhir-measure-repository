# Registry Service

This Spring Boot skeleton connects to the `fmrRegistry` MongoDB database and
exposes an Actuator health endpoint. Submission, publication, and artifact
lifecycle workflows are not implemented.

## Prerequisites

- JDK 21 and Maven 3.9 or later
- A reachable MongoDB instance

## Build and run

From the repository root:

```sh
mvn -pl services/registry-service -am verify
mvn -pl services/registry-service spring-boot:run
```

The service connects to the `fmrRegistry` database at
`mongodb://localhost:27017` by default. Set `REGISTRY_MONGODB_URI` to use
another connection. The database name remains `fmrRegistry` even if the URI
specifies another database.

Check `GET /actuator/health` for service and MongoDB health. The API stub is
maintained in [openapi.yaml](openapi.yaml).
