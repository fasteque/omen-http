# Proposal

## Why

Omen's logs say *that* an application calls a deprecated or rate-limited API, but by design they say it once per endpoint. Teams also need to know *how often* it still happens, so they can graph usage down to zero before a sunset date and alert when it does not drop. Micrometer is how Java and Spring applications publish such metrics.

Today no Omen extension point can count that. `Omen.evaluate` checks the `once` memory before logging and before calling listeners, and skips a suppressed repeat entirely (spec `rule-actions`, requirement "Once or always"). A metrics listener built on `NoticeListener` would count each deprecated endpoint once and then stay flat.

## What Changes

- **`omen-core`: new `MatchListener` extension point.**
  - `Omen.Builder.matchListener(MatchListener)` registers a listener that is called for **every** match, including repeats that `once` keeps out of the logs, notice listeners and the returned list.
  - It is a separate interface from `NoticeListener`, so a match listener cannot be registered as a notice listener by mistake (the code would not compile).
  - Match listeners are called synchronously before the `once` check. Their failures are contained like notice listener failures.
  - `NoticeListener` behaviour is unchanged. Additive, not breaking.
- **New module `ch.fasteque.omen:omen-micrometer`** (package and JPMS module `ch.fasteque.omen.micrometer`):
  - `OmenMetrics`, a `MatchListener` that increments the counter `omen.matches` once per match.
  - Default tags: `rule` (rule id), `level` (lower case) and `host` (request host, `none` when the URI has none).
  - Opt-in tag `endpoint`: the normalized endpoint key, for example `GET api.example.com/v1/users/{id}`. It is off by default to keep cardinality low.
  - `micrometer-core` is `compileOnly`. The only published dependency is `omen-core`, so the application's Micrometer version is used.
- **`omen-spring-boot-starter`:**
  - **New `OmenMetricsAutoConfiguration`.** When Micrometer, `omen-micrometer` and a `MeterRegistry` bean are present, it contributes an `OmenMetrics` bean, so metrics turn on automatically for starter users who have a registry. `omen.metrics.enabled=false` turns it off, and so does `omen.enabled=false`. The README states this.
  - **New property** `omen.metrics.endpoint-tag` (default false).
  - **`MatchListener` beans** are added to the auto-configured `Omen`, the same way `NoticeListener` beans are. As with notice listeners, they are not added to an application-defined `Omen` bean.
  - **Dependencies.** The starter now publishes `omen-micrometer` as well as `omen-spring`. Micrometer itself stays the application's own, so the starter adds no metrics library.
- **README:** a short *Metrics* section for plain Java and Spring Boot. It explains that the counter counts every match, and that the endpoint tag is opt-in because it raises cardinality.
- **Unchanged guarantees:** outside strict mode, requests and responses are never changed. Counting happens inside `evaluate`, after the response has been received, and a failing meter registry cannot affect the call.

Out of scope:
- Actuator endpoints, gauges, timers and distribution summaries.
- Micrometer Observation API integration.
- Tags derived from response headers or values.
- Metrics for an application-defined `Omen` bean without explicit wiring (`matchListener(...)` in their own builder).
- Any change to `omen-okhttp` or `omen-spring`.

## Capabilities

### New Capabilities
- `micrometer-metrics`: How Omen matches become Micrometer metrics. It covers:
  - the counter name;
  - what is counted (every match, repeats included);
  - its tags, including the opt-in endpoint tag;
  - failure containment;
  - the dependency on the application's Micrometer.

### Modified Capabilities
- `rule-actions`:
  - "Once or always" now states that suppressed repeats still reach match listeners.
  - A new requirement defines match listeners: called for every match, called first, and failures contained.
- `spring-boot-starter`:
  - New requirements for automatic metrics registration (`omen.metrics.enabled`, `omen.metrics.endpoint-tag`) and for picking up `MatchListener` beans.
  - "Configuration metadata" now lists the `omen.metrics.*` keys.
- `library-build`:
  - `omen-micrometer` joins the multi-module build, Java 17 and license requirements.
  - New requirements cover its coordinates, module name and dependencies.
  - The starter's published dependencies now include `omen-micrometer`.

## Impact

- **`omen-core`:** a new public interface `ch.fasteque.omen.MatchListener` and a new builder method. `Omen.evaluate` calls match listeners before the `once` check, and its Javadoc changes accordingly. Existing tests are unaffected; new tests are added.
- **Build:**
  - `settings.gradle.kts` gains `include("omen-micrometer")`.
  - The version catalog gains `micrometer-core` 1.18.0 (the version Boot 4.2 manages) and, for starter tests, `spring-boot-micrometer-metrics`.
- **New code:** `omen-micrometer/`, containing `OmenMetrics`, `module-info.java` and tests using `SimpleMeterRegistry`. The starter also gets `OmenMetricsAutoConfiguration`, a second entry in `AutoConfiguration.imports`, and new properties.
- **Publishing:** a fifth artifact in the Central deployment. The shared convention covers it.
- **Docs:** a README *Metrics* section, and a line in *Requirements*.
