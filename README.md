# FHIR Measure Repository

Java 21 / Spring Boot 4 services built with Maven. Services live in `services/`;
shared libraries live in `libs/`.

## Building and testing

Install JDK 21 and Make. Set `JAVA_HOME` to the JDK 21 installation and ensure
`java` is available on `PATH`. From the repository root, run:

```sh
make build-and-test
```

The Maven Wrapper runs the build without a separate Maven installation. It pins
Maven 3.9.16 and verifies its distribution checksum. Spring Boot 4.0.10 manages
shared dependency and plugin versions. The build runs unit/integration tests
and validates the design-first OpenAPI contracts and their references.

- [Identity service](services/identity-service/README.md)
- [Registry service](services/registry-service/README.md)
- [Shared service starter](libs/fmr-service-starter/README.md)
- [Runnable starter sample and local-stack calls](services/starter-sample/README.md)
- [Contribution guide](CONTRIBUTING.md)
- [Unit testing guide](docs/testing.md)

New modules must be included in the root `pom.xml` and inherit its parent
configuration. Deployable services declare `spring-boot-maven-plugin` and
depend on `gov.hhs.cms.fmr:fmr-service-starter`. Shared libraries remain
ordinary JARs without the executable packaging plugin. The root parent sets
the Java 21 release target and inherits Spring Boot's managed dependencies,
compiler settings, and JUnit Platform test configuration.

## Java formatting

The parent POM configures Spotify's `fmt-maven-plugin` for all modules using
Google style, with import sorting disabled. `make build-and-test` checks
formatting without changing files. Apply formatting with:

```sh
make format
```

To check formatting without running the full build, use `./mvnw fmt:check`.
