# Tasks

## 1. Core: match listeners

- [x] 1.1 Add the public `@FunctionalInterface MatchListener { void onMatch(Notice notice); }` with Javadoc, and `Omen.Builder.matchListener(MatchListener)` (null-checked, immutable copy in `Omen`). Verify `./gradlew :omen-core:javadoc` passes with doclint, and `verifyNoRuntimeDependencies` still passes.
- [x] 1.2 In `Omen.evaluate`, call the match listeners right after the `Notice` is built, before the strict and `once` decisions. Contain failures through the diagnostics key `match-listener-failure|<identity>|<rule id>`. Update the `evaluate` and class Javadoc ("Repeats of `once` branches are suppressed entirely" becomes "...from logs, notice listeners and the result; match listeners still receive them"). Verify a new `MatchListenerTest` for:
  - "Repeats still reach match listeners";
  - "Every match is delivered";
  - "Called before notice listeners";
  - "Strict mode";
  - "No match";
  - "Throwing match listener": a JUL handler on `ch.fasteque.omen` sees exactly one WARN across two calls, and the second match listener and the notice listener are still called.

  Also verify that every existing `omen-core` test still passes unchanged.

## 2. omen-micrometer module

- [x] 2.1 Add `micrometer = "1.18.0"` and `micrometer-core` to the catalog. Add `include("omen-micrometer")` and `omen-micrometer/build.gradle.kts`:
  - apply `omen.java-library`;
  - `api(project(":omen-core"))`;
  - `compileOnly` and test `micrometer-core`;
  - JUnit BOM, Jupiter, AssertJ and the launcher;
  - a `verifyRuntimeDependencies` check that allows only `:omen-core`, wired into `check`.

  Verify `./gradlew projects` lists `:omen-micrometer`. Verify the check fails when a `runtimeOnly(libs.micrometer.core)` probe is added, and passes once the probe is removed.
- [x] 2.2 Add `module-info.java` (`ch.fasteque.omen.micrometer`, `requires transitive ch.fasteque.omen`, `requires static micrometer.core`, a single export) and `package-info.java`, disabling only the lint keys the build actually reports (`requires-automatic`, and `exports` if raised). Verify, once 2.3 compiles:
  - `jar --describe-module` shows the module name, the transitive and static requires, and the single export;
  - `javap -v` shows major version 61;
  - the jar contains `META-INF/LICENSE`.
- [x] 2.3 Implement `OmenMetrics` (`implements MatchListener`): the `new OmenMetrics(MeterRegistry)` constructor, and `builder(registry).endpointTag(boolean).build()`. The counter is `omen.matches` with its description and the tags `rule`, `level` (lower case), `host` (lower case or `none`) and the opt-in `endpoint` (`notice.key()`), with counters cached per tag set. Verify `SimpleMeterRegistry` tests, each run through a real `Omen` instance with `matchListener(...)`, for:
  - "Repeats are counted" (JUL shows one logged notice, count 3);
  - "One increment per matching rule";
  - "No match, no increment";
  - "Tags of a deprecation match" (exact tag set);
  - "Paths do not create new series";
  - "Relative URI";
  - "Endpoint tag on" and "Endpoint tag off by default";
  - "Failing registry" (a `SimpleMeterRegistry` subclass whose counters throw; the notice is still returned, logged and delivered);
  - "Strict mode still counts";
  - "Recording into the application's registry".

## 3. Spring Boot starter integration

- [x] 3.1 Add `OmenProperties.Metrics` (`enabled` true, `endpointTag` false, with field Javadoc) under `omen.metrics`. Make `OmenAutoConfiguration` pass `ObjectProvider<MatchListener>.orderedStream()` to `OmenFactory`, which registers each one with `matchListener`. Verify:
  - "Application match listener bean" (two notices for two same-endpoint responses with a `once` rule);
  - a match listener bean is not added to a user-defined `Omen` bean;
  - every existing starter test still passes.
- [x] 3.2 Add `OmenMetricsAutoConfiguration` as designed:
  - `afterName` Boot's `CompositeMeterRegistryAutoConfiguration`;
  - `@ConditionalOnBooleanProperty` on `omen.enabled` and `omen.metrics.enabled`;
  - `@ConditionalOnClass` on `MeterRegistry` and `OmenMetrics`;
  - `@ConditionalOnSingleCandidate(MeterRegistry.class)`;
  - a `@ConditionalOnMissingBean` `OmenMetrics` bean honouring `endpoint-tag`;
  - a second line in `AutoConfiguration.imports`.

  Update the starter build: `api(project(":omen-micrometer"))`, `compileOnly` and test `micrometer-core`, test `spring-boot-micrometer-metrics` (catalog entry), and `verifyRuntimeDependencies` allowing `:omen-micrometer`. Verify `ApplicationContextRunner` tests with Boot's metrics auto-configurations and a simple registry for:
  - "Counter with Spring Boot metrics" (end-to-end through a `RestClient` from the context's builder and `MockWebServer`, count 2);
  - "Metrics switched off" (no meter, notices still logged);
  - `omen.enabled=false` (no `OmenMetrics` bean);
  - "Endpoint tag from properties";
  - "No meter registry";
  - "Micrometer absent" (`FilteredClassLoader("io.micrometer")`);
  - "User-defined Omen bean" (the instance is unchanged, the `OmenMetrics` bean exists, and wiring it with `matchListener` makes the counter count).
- [x] 3.3 Update `ConfigurationMetadataTest` for `omen.metrics.enabled` and `omen.metrics.endpoint-tag`. Verify "Metadata present" (both keys described) and "Metrics defaults documented" (true and false).

## 4. Documentation and integration

- [x] 4.1 README:
  - add a *Metrics* section after *Spring Boot*: the dependency line, a plain-Java `matchListener(new OmenMetrics(registry))` snippet, the counting rule (every match, repeats included), the tag table, the opt-in endpoint tag with its cardinality warning and a `MeterFilter` pointer, and Spring Boot behaviour: a prominent note that metrics turn on automatically for starter users who have a `MeterRegistry` bean, with `omen.metrics.enabled=false` to opt out; `omen.metrics.endpoint-tag`; wiring for a user-defined `Omen`;
  - add a `matchListener` line to *Custom rules* or the listener mention in *Quick start*;
  - add "`omen-micrometer`: Micrometer 1.x, tested against 1.18" to *Requirements*.

  Verify that the README example test still passes, and that the snippet's API names match the code (`MatchListener`, `matchListener`, `OmenMetrics`).
- [x] 4.2 Run `./gradlew build` and the CI matrix locally (`-Pomen.testJavaVersion=17` and `21`). Verify:
  - `publishToMavenLocal -Pversion=0.3.0-SNAPSHOT` into a throwaway repository produces `omen-micrometer`'s jar, sources, javadoc, `.pom` and `.module`, with `omen-core` as its only POM dependency;
  - the starter POM lists exactly `omen-spring` and `omen-micrometer`;
  - `omen-okhttp` and `omen-spring` have no source changes.

## Workflow follow-up

- Review the change, then archive it with the OpenSpec archive workflow. That creates the `micrometer-metrics` main spec and merges the `rule-actions`, `spring-boot-starter` and `library-build` deltas.
- Release as 0.3.0 following `RELEASING.md`.
