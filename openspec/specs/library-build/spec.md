# library-build Specification

## Purpose

Defines how the Omen project is built and what a consumer of the published `omen-core` artifact can rely on: bytecode level, dependencies, coordinates, module name and licensing.

## Requirements

### Requirement: Multi-module build
The repository SHALL be a Gradle (Kotlin DSL) multi-module build in which each published artifact is its own subproject sharing one set of build conventions. This change SHALL contain exactly one library subproject, `omen-core`.

#### Scenario: Building from a clean checkout
- **WHEN** a developer runs `./gradlew build` in a clean checkout with no JDK 25 installed
- **THEN** the build provisions the required toolchain, compiles `omen-core`, runs its tests and succeeds

#### Scenario: Adding a later module
- **WHEN** a new adapter subproject applies the shared library convention
- **THEN** it inherits the same group, version, Java level, test setup and license metadata without repeating them

### Requirement: Java 17 compatibility
`omen-core` SHALL produce class files that run on Java 17 and SHALL compile only against the Java 17 platform API, even though the build uses a newer JDK.

#### Scenario: Class file version
- **WHEN** the compiled `omen-core` classes are inspected
- **THEN** their class file major version is 61 (Java 17)

#### Scenario: Newer API usage is rejected
- **WHEN** source code in `omen-core` references an API introduced after Java 17
- **THEN** compilation fails

### Requirement: Zero runtime dependencies
`omen-core` SHALL declare no runtime or compile-scope dependencies; only test-scoped dependencies are allowed.

#### Scenario: Published dependency list
- **WHEN** the runtime classpath of `omen-core` is resolved
- **THEN** it contains no artifacts other than `omen-core` itself

### Requirement: Coordinates and module name
`omen-core` SHALL use Maven coordinates `ch.fasteque.omen:omen-core`, Java base package `ch.fasteque.omen`, and SHALL be a named JPMS module `ch.fasteque.omen` that exports only its public API packages.

#### Scenario: Internal packages are hidden
- **WHEN** a modular consumer requires `ch.fasteque.omen` and tries to use a class from an internal package
- **THEN** compilation of the consumer fails because the package is not exported

### Requirement: Apache 2.0 license
The repository and every built jar SHALL carry the Apache License 2.0.

#### Scenario: License shipped in jar
- **WHEN** the `omen-core` jar is opened
- **THEN** it contains the Apache 2.0 license text under `META-INF/`
