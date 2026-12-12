# Spec Delta

## MODIFIED Requirements

### Requirement: Multi-module build
The repository SHALL be a Gradle (Kotlin DSL) multi-module build in which each published artifact is its own subproject sharing one set of build conventions. The library subprojects SHALL be `omen-core`, `omen-okhttp` and `omen-spring`.

#### Scenario: Building from a clean checkout
- **WHEN** a developer runs `./gradlew build` in a clean checkout with no JDK 25 installed
- **THEN** the build provisions the required toolchain, compiles `omen-core`, `omen-okhttp` and `omen-spring`, runs their tests and succeeds

#### Scenario: Adding a later module
- **WHEN** a new adapter subproject applies the shared library convention
- **THEN** it inherits the same group, version, Java level, test setup and license metadata without repeating them

### Requirement: Java 17 compatibility
Every published module SHALL produce class files that run on Java 17 and SHALL compile only against the Java 17 platform API, even though the build uses a newer JDK.

#### Scenario: Class file version
- **WHEN** the compiled classes of `omen-core`, `omen-okhttp` and `omen-spring` are inspected
- **THEN** their class file major version is 61 (Java 17)

#### Scenario: Newer API usage is rejected
- **WHEN** source code in a published module references an API introduced after Java 17
- **THEN** compilation fails

### Requirement: Apache 2.0 license
The repository and every built jar SHALL carry the Apache License 2.0.

#### Scenario: License shipped in jar
- **WHEN** the `omen-core`, `omen-okhttp` or `omen-spring` jar is opened
- **THEN** it contains the Apache 2.0 license text under `META-INF/`

## ADDED Requirements

### Requirement: Spring adapter dependencies
`omen-spring` SHALL declare `omen-core` as its only published dependency, exposed to consumers' compile classpath. Spring Framework and Reactor SHALL be compile-only, so consumers supply their own versions. Test-only libraries SHALL NOT appear in its published dependencies.

#### Scenario: Published dependency list
- **WHEN** the runtime dependencies of `omen-spring` are listed
- **THEN** they are exactly `ch.fasteque.omen:omen-core`, with no `org.springframework` or `io.projectreactor` artifact

### Requirement: Spring adapter coordinates and module name
`omen-spring` SHALL use Maven coordinates `ch.fasteque.omen:omen-spring`, Java package `ch.fasteque.omen.spring`, and SHALL be a named JPMS module `ch.fasteque.omen.spring` that exports only that package.

#### Scenario: Spring adapter module resolves
- **WHEN** a modular consumer requires `ch.fasteque.omen.spring` and the Spring modules it uses
- **THEN** it can use the adapters and the `ch.fasteque.omen` API without requiring `ch.fasteque.omen` separately
