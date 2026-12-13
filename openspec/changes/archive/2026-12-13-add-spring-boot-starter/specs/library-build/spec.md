# Spec Delta

## MODIFIED Requirements

### Requirement: Multi-module build
The repository SHALL be a Gradle (Kotlin DSL) multi-module build in which each published artifact is its own subproject sharing one set of build conventions. The library subprojects SHALL be `omen-core`, `omen-okhttp`, `omen-spring` and `omen-spring-boot-starter`.

#### Scenario: Building from a clean checkout
- **WHEN** a developer runs `./gradlew build` in a clean checkout with no JDK 25 installed
- **THEN** the build provisions the required toolchain, compiles `omen-core`, `omen-okhttp`, `omen-spring` and `omen-spring-boot-starter`, runs their tests and succeeds

#### Scenario: Adding a later module
- **WHEN** a new adapter subproject applies the shared library convention
- **THEN** it inherits the same group, version, Java level, test setup and license metadata without repeating them

### Requirement: Java 17 compatibility
Every published module SHALL produce class files that run on Java 17 and SHALL compile only against the Java 17 platform API, even though the build uses a newer JDK.

#### Scenario: Class file version
- **WHEN** the compiled classes of `omen-core`, `omen-okhttp`, `omen-spring` and `omen-spring-boot-starter` are inspected
- **THEN** their class file major version is 61 (Java 17)

#### Scenario: Newer API usage is rejected
- **WHEN** source code in a published module references an API introduced after Java 17
- **THEN** compilation fails

### Requirement: Apache 2.0 license
The repository and every built jar SHALL carry the Apache License 2.0.

#### Scenario: License shipped in jar
- **WHEN** the `omen-core`, `omen-okhttp`, `omen-spring` or `omen-spring-boot-starter` jar is opened
- **THEN** it contains the Apache 2.0 license text under `META-INF/`

## ADDED Requirements

### Requirement: Spring Boot starter dependencies
`omen-spring-boot-starter` SHALL declare `omen-spring` as its only published dependency, exposed to consumers' compile classpath, so that it brings `omen-core` too. Spring Boot, Spring Framework and Reactor SHALL be compile-only, so the application's own Spring Boot 4 version decides which ones are used. Test-only libraries and annotation processors SHALL NOT appear in its published dependencies.

#### Scenario: Published dependency list
- **WHEN** the runtime dependencies of `omen-spring-boot-starter` are listed
- **THEN** they are `ch.fasteque.omen:omen-spring` and, through it, `ch.fasteque.omen:omen-core`, with no `org.springframework` or `io.projectreactor` artifact

#### Scenario: Application Spring Boot version wins
- **WHEN** an application on a Spring Boot 4 version other than the one the starter was built with adds the starter
- **THEN** its resolved Spring Boot and Spring Framework versions are the same as without the starter

### Requirement: Spring Boot starter coordinates and module name
`omen-spring-boot-starter` SHALL use Maven coordinates `ch.fasteque.omen:omen-spring-boot-starter` and Java package `ch.fasteque.omen.spring.boot`. Its jar SHALL declare the stable module name `ch.fasteque.omen.spring.boot`.

#### Scenario: Module name in the jar
- **WHEN** the `omen-spring-boot-starter` jar's manifest is read
- **THEN** it declares `Automatic-Module-Name: ch.fasteque.omen.spring.boot`

#### Scenario: Not a Spring Boot-reserved name
- **WHEN** the published artifact id is inspected
- **THEN** it does not start with `spring-boot`
