# Spec Delta

## MODIFIED Requirements

### Requirement: Multi-module build
The repository SHALL be a Gradle (Kotlin DSL) multi-module build in which each published artifact is its own subproject sharing one set of build conventions. The library subprojects SHALL be `omen-core`, `omen-okhttp`, `omen-spring`, `omen-micrometer` and `omen-spring-boot-starter`.

#### Scenario: Building from a clean checkout
- **WHEN** a developer runs `./gradlew build` in a clean checkout with no JDK 25 installed
- **THEN** the build provisions the required toolchain, compiles `omen-core`, `omen-okhttp`, `omen-spring`, `omen-micrometer` and `omen-spring-boot-starter`, runs their tests and succeeds

#### Scenario: Adding a later module
- **WHEN** a new adapter subproject applies the shared library convention
- **THEN** it inherits the same group, version, Java level, test setup and license metadata without repeating them

### Requirement: Java 17 compatibility
Every published module SHALL produce class files that run on Java 17 and SHALL compile only against the Java 17 platform API, even though the build uses a newer JDK.

#### Scenario: Class file version
- **WHEN** the compiled classes of `omen-core`, `omen-okhttp`, `omen-spring`, `omen-micrometer` and `omen-spring-boot-starter` are inspected
- **THEN** their class file major version is 61 (Java 17)

#### Scenario: Newer API usage is rejected
- **WHEN** source code in a published module references an API introduced after Java 17
- **THEN** compilation fails

### Requirement: Apache 2.0 license
The repository and every built jar SHALL carry the Apache License 2.0.

#### Scenario: License shipped in jar
- **WHEN** the `omen-core`, `omen-okhttp`, `omen-spring`, `omen-micrometer` or `omen-spring-boot-starter` jar is opened
- **THEN** it contains the Apache 2.0 license text under `META-INF/`

### Requirement: Spring Boot starter dependencies
`omen-spring-boot-starter` SHALL declare `omen-spring` and `omen-micrometer` as its only published dependencies, exposed to consumers' compile classpath, so that it brings `omen-core` too. Spring Boot, Spring Framework, Reactor and Micrometer SHALL be compile-only, so the application's own Spring Boot 4 version decides which ones are used. Test-only libraries and annotation processors SHALL NOT appear in its published dependencies.

#### Scenario: Published dependency list
- **WHEN** the runtime dependencies of `omen-spring-boot-starter` are listed
- **THEN** they are `ch.fasteque.omen:omen-spring`, `ch.fasteque.omen:omen-micrometer` and, through them, `ch.fasteque.omen:omen-core`, with no `org.springframework`, `io.projectreactor` or `io.micrometer` artifact

#### Scenario: Application Spring Boot version wins
- **WHEN** an application on a Spring Boot 4 version other than the one the starter was built with adds the starter
- **THEN** its resolved Spring Boot and Spring Framework versions are the same as without the starter

## ADDED Requirements

### Requirement: Micrometer module dependencies
`omen-micrometer` SHALL declare `omen-core` as its only published dependency, exposed to consumers' compile classpath. Micrometer SHALL be compile-only, so consumers supply their own version. Test-only libraries SHALL NOT appear in its published dependencies.

#### Scenario: Published dependency list
- **WHEN** the runtime dependencies of `omen-micrometer` are listed
- **THEN** they are exactly `ch.fasteque.omen:omen-core`, with no `io.micrometer` artifact

### Requirement: Micrometer module coordinates and module name
`omen-micrometer` SHALL use Maven coordinates `ch.fasteque.omen:omen-micrometer`, Java package `ch.fasteque.omen.micrometer`, and SHALL be a named JPMS module `ch.fasteque.omen.micrometer` that exports only that package.

#### Scenario: Micrometer module resolves
- **WHEN** a modular consumer requires `ch.fasteque.omen.micrometer` and `micrometer.core`
- **THEN** it can use the metrics listener and the `ch.fasteque.omen` API without requiring `ch.fasteque.omen` separately
