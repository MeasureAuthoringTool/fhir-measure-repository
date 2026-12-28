# Identity Service

This Spring Boot skeleton connects to the `fmrIdentity` MongoDB database and
exposes an Actuator health endpoint.

## Prerequisites

- JDK 21 (the included Maven Wrapper does not require a separate Maven installation)
- A reachable MongoDB instance

## Build and run

From the repository root:

```sh
./mvnw -pl services/identity-service -am verify
./mvnw -pl services/identity-service spring-boot:run
```

The service connects to the `fmrIdentity` database at `localhost:27017` by
default using `DBUSER` and `DBPASS`. Set `IDENTITY_MONGODB_URI` to use another
connection. See the [MongoDB configuration guide](../../CONTRIBUTING.md#local-mongodb-configuration).

The service listens on port `8181` by default. Check its health with:

```sh
curl -i http://localhost:8181/actuator/health
```

Set `SERVER_PORT` to override the port when needed.
