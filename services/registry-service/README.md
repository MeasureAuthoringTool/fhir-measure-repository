# Registry Service

This Spring Boot skeleton connects to the `fmrRegistry` MongoDB database and
exposes an Actuator health endpoint.

## Prerequisites

- JDK 21 (the included Maven Wrapper does not require a separate Maven installation)
- A reachable MongoDB instance

## Build and run

From the repository root:

```sh
./mvnw -pl services/registry-service -am verify
./mvnw -pl services/registry-service spring-boot:run
```

The service connects to the `fmrRegistry` database at `localhost:27017` by
default using `DBUSER` and `DBPASS`. Set `REGISTRY_MONGODB_URI` to use another
connection. See the [MongoDB configuration guide](../../CONTRIBUTING.md#local-mongodb-configuration).

The service listens on port `8182` by default. Check its health with:

```sh
curl -i http://localhost:8182/actuator/health
```

Set `SERVER_PORT` to override the port when needed. The API stub is maintained
in [openapi.yaml](openapi.yaml).
