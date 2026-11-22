# Proposal

## Why

APIs announce end of life (`Deprecation`, RFC 9745; `Sunset`, RFC 8594) and throttling (`RateLimit*`) through response headers, but client code almost never reacts to them, and teams keep hand-writing one-off interceptors per SDK. Omen needs a dependency-free core that holds the generic rule layer (match → condition → action) before any HTTP-client adapter can be built on it. This is the first change in the repository, so it also lays down the Gradle multi-module build that later adapters will join.

## What Changes

- Replace the single-project IntelliJ starter build (root `src/`, `version = 1.0-SNAPSHOT`) with a Gradle (Kotlin DSL) multi-module build: shared convention plugin, version catalog, Java toolchain JDK 25 compiling with `release = 17`, group `ch.fasteque.omen`, Apache 2.0 license.
- Add the `omen-core` module (artifact `ch.fasteque.omen:omen-core`) with zero runtime dependencies:
  - A client-agnostic evaluation entry point that takes a response description (method, URI, status, headers) and applies all configured rules.
  - Rule model: case-insensitive header match, a fixed v0.1 set of conditions (present, equals, regex, date within N days, date in the past, number below N), and escalation (ordered condition → level branches within one rule).
  - Actions: log via `System.Logger` at a configured level, `once` (default) or `always`; user-supplied listeners receiving a structured notice; strict mode that throws instead of logging.
  - Warn-once de-duplication keyed by rule + level + method + host + normalized path, pluggable key function, bounded store (default 10,000 keys).
  - Tolerant header parsing (HTTP-date, RFC 9745 structured date, integers, `Link`, RateLimit structured fields): malformed input never throws.
  - Injectable clock.
  - Presets: Deprecation/Sunset (with `Link` relations) and rate limit nearly exhausted (`X-RateLimit-Remaining`, `RateLimit-Remaining`, `RateLimit`) with an absolute "remaining below N" threshold.
- Unit tests for every condition, parser (RFC examples plus malformed input), preset, de-dup and strict-mode behaviour.

Out of scope for this change: `omen-okhttp` and `omen-spring` adapters (separate changes), Micrometer, Spring Boot starter, Ktor, Maven Central publishing.

Deferred to v0.2: a percentage rate-limit threshold and joining `RateLimit` with `RateLimit-Policy` (quota and window). This narrows the brief, which lists `RateLimit-Policy` for v0.1; in this change `RateLimit-Policy` is ignored.

## Capabilities

### New Capabilities
- `library-build`: How the project is built and what consumers of `omen-core` can rely on (Java 17 bytecode, zero runtime dependencies, coordinates, module name, multi-module layout).
- `header-rules`: Rule definition and evaluation: header matching, the v0.1 condition set, escalation, the evaluation entry point, clock injection, tolerance of malformed headers.
- `rule-actions`: What happens when a rule matches: logging with level and once/always, listeners and the notice they receive, strict mode, and the read-only guarantee.
- `notice-deduplication`: Which repeats count as "the same" for `once` actions: key composition, path normalization, pluggable key, bounded store, thread safety.
- `deprecation-preset`: Built-in rule for `Deprecation`, `Sunset` and `Link` relations with default escalation.
- `rate-limit-preset`: Built-in rule for remaining-quota headers across the legacy and current IETF formats with a configurable absolute threshold.

### Modified Capabilities
- None (no existing specs).

## Impact

- Build: root `build.gradle.kts` and `settings.gradle.kts` rewritten; empty root `src/` removed; new `gradle/libs.versions.toml`, `build-logic/` convention plugin, `omen-core/` module, `LICENSE`. Gradle wrapper (9.8.0) is kept. JDK 25 is not installed locally (only Corretto 21), so toolchain auto-provisioning is required.
- Public API: new package `ch.fasteque.omen` (and `ch.fasteque.omen.preset`). This is the API the OkHttp and Spring adapters will call; its shape is settled in design.md (the brief left it open).
- Dependencies: none at runtime; JUnit Jupiter (already used by the starter build) and AssertJ for tests only.
