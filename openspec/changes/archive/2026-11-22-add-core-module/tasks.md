# Tasks

## 1. Gradle multi-module skeleton

- [x] 1.1 Delete the empty root `src/` tree and strip the root `build.gradle.kts` of the `java` plugin and dependencies; verify `git status` shows only those changes
- [x] 1.2 Add `gradle.properties` (`group=ch.fasteque.omen`, `version=0.1.0-SNAPSHOT`) and `gradle/libs.versions.toml` (JUnit BOM 6.0.0, AssertJ latest stable); verify `./gradlew help` succeeds
- [x] 1.3 Rewrite `settings.gradle.kts`: `includeBuild("build-logic")` in `pluginManagement`, foojay toolchain resolver (latest stable), central repositories with `FAIL_ON_PROJECT_REPOS`, `include("omen-core")`; verify `./gradlew projects` lists `:omen-core`
- [x] 1.4 Create `build-logic` included build with precompiled plugin `omen.java-library` (java-library, toolchain 25, `release = 17`, `-Xlint:all -Werror`, sources/javadoc jars, JUnit Platform, LICENSE into `META-INF/`); verify `./gradlew :omen-core:javaToolchains` reports JDK 25 is provisioned
- [x] 1.5 Add Apache 2.0 `LICENSE` at the repository root; verify the file is the unmodified Apache 2.0 text
- [x] 1.6 Create `omen-core/build.gradle.kts` applying `omen.java-library` with test-only JUnit and AssertJ, plus a `verifyNoRuntimeDependencies` task wired into `check`; verify it passes now and fails when a temporary `implementation` dependency is added
- [x] 1.7 Add `omen-core/src/main/java/module-info.java` exporting `ch.fasteque.omen` and `ch.fasteque.omen.preset` only, with placeholder package-info files; verify `./gradlew build` passes, `javap -v` on a class shows major version 61, `jar --describe-module` lists only the two exports, and the jar contains `META-INF/LICENSE`

## 2. Parsing (internal)

- [x] 2.1 Implement HTTP-date parsing (IMF-fixdate, RFC 850 with RFC 9110 two-digit year rule, asctime) returning `Optional<Instant>`; verify unit tests with RFC 9110 examples and malformed inputs (empty, wrong weekday/month names, bad zone, out-of-range fields) never throw
- [x] 2.2 Implement the structured-field subset (integer, string, token, `@` date bare items; list of items with parameters); verify tests with `@1688169599`, `"burst";r=40;t=1, "daily";r=5;t=3600`, and malformed inputs (unterminated string, `@` without digits, integer overflow, trailing garbage)
- [x] 2.3 Implement the `Link` header parser (commas outside `<…>`/quotes, rel lists, case-insensitive, relative resolution); verify tests with RFC 8288 and RFC 9745 examples, multiple values, and unterminated `<`

## 3. Rule model and conditions

- [x] 3.1 Add `Level` (with `System.Logger.Level` mapping), `ResponseInfo` (defensive, case-insensitive, immutable headers) and `Notice` records; verify tests for case-insensitive lookup, caller map unchanged after construction, and level mapping
- [x] 3.2 Add sealed `Condition` and `Conditions` factory (present, equalTo, matches, dateWithin, dateInPast, below; no combinators) evaluated per header value against an injected clock; verify tests for every header-rules condition scenario, including multi-value, comma-in-date, regex full match and invalid regex rejected at build time
- [x] 3.3 Add `Rule`, `RuleSource` and the staged rule builder (`header`, `id`, `when…`, `log`, `once/always`, `listener`) with first-match-wins escalation; verify tests for the escalation scenarios (including OR through two same-level branches), default `once` frequency and default id `x-api-warn`
- [x] 3.4 Add internal evaluator SPI and malformed-value handling (condition does not hold, DEBUG once per rule/header/endpoint); verify tests for "Garbage date" and "Repeated garbage" scenarios

## 4. De-duplication

- [x] 4.1 Add `EndpointKeyFunction` with the default normalization (method upper-case, host lower-case, non-default port, query/fragment dropped, digit and UUID segments to `{id}`, trailing slash removed, empty path `/`); verify tests for every default-key scenario in the notice-deduplication spec
- [x] 4.2 Implement the bounded seen-key store (concurrent set, atomic first add, clear-on-overflow with DEBUG record, bound > 0); verify tests for the bound-of-2 scenario, invalid bound, and a 16-thread race emitting exactly one notice

## 5. Omen instance and actions

- [x] 5.1 Implement `Omen.builder()` (rule/preset, listener, clock, keyFunction, maxDedupKeys, logging, strict, build) with duplicate-id detection and the internal log-sink hook; verify tests for duplicate id failure and builder defaults
- [x] 5.2 Implement `evaluate` pipeline: ordered rules, notice construction, once/always via the store (scope rule + level + key), logging to `ch.fasteque.omen`, instance then rule listeners; verify tests for notice content, once/always, escalation not suppressed, listener ordering, logging disabled
- [x] 5.3 Contain listener exceptions and unexpected rule failures (WARN once, other rules and listeners continue, no throw); verify tests for "Failing listener", "Unexpected failure" and "Headers untouched"
- [x] 5.4 Implement strict mode with `OmenStrictModeException` (all failing notices, minimum level defaulting to WARN, `once` ignored for failing notices, not logged, listeners still called, malformed never fails); verify tests for every strict-mode scenario
- [x] 5.5 Write Javadoc for every exported type, documenting defaults (`once`, strict minimum WARN, once per instance, bound 10,000); verify `./gradlew :omen-core:javadoc` passes with `-Werror`

## 6. Presets

- [x] 6.1 Implement `Presets.deprecation()` / `DeprecationPreset` (Deprecation formats, Sunset, Link relations, escalation ERROR once / WARN once / INFO once, `sunsetWithin`, `id`, `sunsetAlways`, attributes and successor in message); verify tests for every deprecation-preset scenario with a fixed clock at 2026-11-22T00:00:00Z
- [x] 6.2 Implement `Presets.rateLimit()` / `RateLimitPreset` (three sources, lowest value wins, `RateLimit-Policy` ignored, absolute `below`, WARN `always` by default, `level`, `once`, attributes); verify tests for every rate-limit-preset scenario
- [x] 6.3 Document both presets in Javadoc with the headers understood and the defaults; verify `./gradlew :omen-core:javadoc` passes

## 7. Integration check

- [x] 7.1 Add an end-to-end test building Omen exactly as in the brief's example (deprecation preset, rate limit below 10, custom `X-Api-Warn` rule, listener) and evaluating a response with all three signals; verify three notices in rule order and that `./gradlew clean build` passes from a clean checkout
- [x] 7.2 Run `openspec validate add-core-module --strict`; verify it reports no errors or warnings

## Workflow follow-up

- Archive the change after review, then start the `omen-okhttp` and `omen-spring` adapter changes against the API settled in design.md.
