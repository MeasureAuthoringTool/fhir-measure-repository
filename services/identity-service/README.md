# Identity Service

This Spring Boot skeleton connects to the `fmrIdentity` MongoDB database and
exposes an Actuator health endpoint. Identity and authorization workflows are
not implemented.

## Prerequisites

- JDK 21 and Maven 3.9 or later
- A reachable MongoDB instance

## Build and run

From the repository root:

```sh
mvn -pl services/identity-service -am verify
mvn -pl services/identity-service spring-boot:run
```

The service connects to the `fmrIdentity` database at
`mongodb://localhost:27017` by default. Set `IDENTITY_MONGODB_URI` to use
another connection.
