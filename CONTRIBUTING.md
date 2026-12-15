# Contributing

## Repository layout

Organize components by what they do, not by language:

- [`services/`](services/): deployable backend services.
- [`libs/`](libs/): shared libraries and plugins loaded by services.
- [`infra/`](infra/): infrastructure and deployment configuration shared across services.
- [`docs/`](docs/): repository-wide architecture and operational documentation.

Give each new service or library its own README with prerequisites and local build
and test commands. Keep component-specific setup instructions next to the component.

## Building and testing

Install JDK 21, Maven 3.9 or later, and Make. Set `JAVA_HOME` to the JDK 21
installation and ensure `java` and `mvn` are available on `PATH`. From the
repository root, run:

```sh
make build-and-test
```

This runs `mvn verify` for the root Maven reactor, building and testing its
registered Java modules. There are no Java modules in the repository yet. The
scan service is not part of this command.

Java modules should inherit from the root `fhir-measure-repository-parent` POM
and be listed by relative path in its `<modules>` element. The parent imports
the Spring Boot dependency BOM and configures Java 21. Each module must declare
its own SemVer `<version>` rather than inheriting the parent version, so modules
can be released independently. For a module directly under `services/` or
`libs/`, the parent declaration is:

```xml
<parent>
  <groupId>gov.cms.madie</groupId>
  <artifactId>fhir-measure-repository-parent</artifactId>
  <version>0.1.0</version>
  <relativePath>../../pom.xml</relativePath>
</parent>
```

Declare the module's own `<version>` outside its `<parent>` element.

## Reporting issues

Report application bugs and feature requests in the
[MADiE application support tracker](https://oncprojectracking.healthit.gov/support/projects/MADIE/summary),
not in GitHub Issues. Filing development tickets in CMS Jira is restricted to
registered, approved users.

## Making changes

1. Branch from `main` and keep changes focused. Start every commit message
   with the related Jira ticket key, followed by a colon and a space:
   `MAT-10787: initial commit setting up project structure and documentation`.
2. Follow the [unit testing guide](docs/testing.md) when writing or editing unit
   tests. Run the affected components' documented checks and update any
   documentation affected by the change.
3. Open a pull request against `main`. Link the existing CMS Jira development
   ticket and describe how you validated the change.

Do not commit credentials or patient information. Use synthetic data for examples
and tests, and put only placeholder values in `.env.example`.
