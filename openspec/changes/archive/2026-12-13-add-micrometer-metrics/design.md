# Design

## Context

How `Omen.evaluate` handles one rule today (`omen-core`, `Omen.java`):
1. It builds the `Notice`.
2. It works out whether the notice fails in strict mode.
3. For a `once` branch outside strict failure, it asks `SeenKeys.firstTime(ruleId|level|endpointKey)` and skips with `continue` when the key was already seen.
4. Only then does it log, add the notice to the returned list and call `notifyListeners`.

So `NoticeListener`s never see a suppressed repeat. That is the specified behaviour (`rule-actions`, "Once or always"), and existing users rely on it: listeners that send alerts must not fire per request. A metric that answers "how often is this deprecated API still called?" therefore needs a different delivery point. The `Notice` is already built before the `once` check, so delivering it earlier costs nothing.

Other facts this design relies on:
- **Micrometer version.** Spring Boot 4.2.0 manages Micrometer 1.18.0. `micrometer-core` ships no `module-info`; its automatic module name is `micrometer.core`.
- **Boot's metrics module.** Boot 4.2 puts metrics in the `spring-boot-micrometer-metrics` module. `CompositeMeterRegistryAutoConfiguration` and `SimpleMetricsExportAutoConfiguration` are in `org.springframework.boot.micrometer.metrics.autoconfigure`, and the composite registry is the `@Primary` `MeterRegistry` when several exist.
- **Existing patterns to mirror.** The starter's `OmenAutoConfiguration` already collects `NoticeListener` beans with `ObjectProvider.orderedStream()` and backs off for a user-defined `Omen`. `omen-spring` shows the pattern for an optional third-party automatic module: `requires static`, plus the `-Xlint:-requires-automatic` and `-Xlint:-exports` keys.

## Goals / Non-Goals

**Goals:**
- Count every match without weakening warn-once for logs and notice listeners.
- Make the right registration hard to get wrong: the metrics listener cannot be passed to `listener(...)`.
- Keep series cardinality bounded by default (rule ids × levels × hosts), with the endpoint tag as an explicit opt-in.
- Spring Boot: zero code. A `MeterRegistry` bean plus the starter is enough.

**Non-Goals:**
- Per-rule match listeners (`Rule.Branches.matchListener`). Instance-level is enough for metrics, and this can be added later without breaking anything.
- A `MeterBinder` or registry-agnostic SPI, Observation API spans, gauges, timers, or tags derived from header values.
- Bounding cardinality inside Omen. Micrometer's `MeterFilter` (for example `maximumAllowableTags`) is the tool for that, and the README points to it.

## Decisions

### Core: a separate `MatchListener` interface
```java
@FunctionalInterface
public interface MatchListener {
    /** Called for every rule match, including repeats that once suppresses; see Omen.Builder#matchListener. */
    void onMatch(Notice notice);
}
```
- `Omen.Builder.matchListener(MatchListener)` is added. `Omen` keeps an immutable `List<MatchListener>`.
- **Where in `evaluate`.** The match listeners run right after `new Notice(...)`, before the strict and `once` decisions. Each call goes through the same containment as `notifyListener`, with the diagnostics key `match-listener-failure|<identity>|<rule id>`, so a failure logs one WARN per listener and rule and never escapes.
- **Alternatives considered:**
  - Deliver repeats to `NoticeListener` with a new `Notice.repeat()` flag. Rejected: adding a record component breaks the `Notice` constructor, which is public API, and every existing listener would suddenly receive repeats.
  - A delivery option on `listener(l, Delivery.EVERY_MATCH)`. Rejected: a metrics listener registered with the plain overload would silently undercount. With separate types the wrong registration does not compile.
  - Counting inside core. Rejected: core stays dependency-free and metrics-agnostic.
- **The notice passed for a suppressed repeat** is the one that match produced, with the same evaluation instant. No new field says "suppressed". A listener that needs to know can compare it with the notices returned from `evaluate`, and none of this change's users need it.

### `omen-micrometer`: `OmenMetrics`
- **Class.** `public final class OmenMetrics implements MatchListener`, created with `new OmenMetrics(MeterRegistry)` or `OmenMetrics.builder(registry).endpointTag(true).build()`. Instances are immutable and thread-safe.
- **Counter.** Name `omen.matches`, description "Omen rule matches, including repeats that once keeps out of the logs".
  - The name says what is counted: every match, not only the notices that are logged (user decision).
  - **Alternative: `omen.notices`.** Rejected: once-suppressed repeats are not logged or delivered as notices, so the name would suggest a smaller number than the counter reports.
- **Tags:**
  - `rule`: `notice.ruleId()`;
  - `level`: `notice.level().name().toLowerCase(Locale.ROOT)`;
  - `host`: `notice.uri().getHost()`, lower-cased, or `none` when absent;
  - `endpoint`, opt-in: `notice.key()`, the de-duplication endpoint key. It is already normalized and honours a custom `EndpointKeyFunction`.
- **Meter lookup.** Counters are cached in a `ConcurrentHashMap` keyed by a small record of the tag values, so the hot path is one map lookup plus `increment()`. The cache grows only with the series the registry would hold anyway.
- **No try/catch in `OmenMetrics`.** Core already contains match-listener failures. Swallowing them here too would hide them from Omen's once-per-listener WARN.
- **Build:**
  - New subproject `omen-micrometer/` applying `omen.java-library`.
  - `api(project(":omen-core"))`, `compileOnly(libs.micrometer.core)`, and `testImplementation(libs.micrometer.core)`.
  - A `verifyRuntimeDependencies` check like the starter's, allowing only `:omen-core`.
- **JPMS:**
  ```java
  module ch.fasteque.omen.micrometer {
      requires transitive ch.fasteque.omen;
      requires static micrometer.core;
      exports ch.fasteque.omen.micrometer;
  }
  ```
  Module-local lint exceptions match `omen-spring`: `-Xlint:-requires-automatic`, plus `-Xlint:-exports` if the public signature using `MeterRegistry` triggers it. The task verifies the module with `jar --describe-module`.
- **Catalog:** `micrometer = "1.18.0"` with `micrometer-core`.

### Starter: `OmenMetricsAutoConfiguration`, separate from `OmenAutoConfiguration`
```java
@AutoConfiguration(afterName = "org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration")
@ConditionalOnBooleanProperty(name = {"omen.enabled", "omen.metrics.enabled"}, matchIfMissing = true)
@ConditionalOnClass({MeterRegistry.class, OmenMetrics.class})
@ConditionalOnSingleCandidate(MeterRegistry.class)
@EnableConfigurationProperties(OmenProperties.class)
public final class OmenMetricsAutoConfiguration {
    @Bean @ConditionalOnMissingBean
    OmenMetrics omenMetrics(MeterRegistry registry, OmenProperties properties) { ... endpointTag(properties.getMetrics().isEndpointTag()) ... }
}
```
- **Why separate.** A bean condition on `MeterRegistry` must run after Boot's registry auto-configurations. A nested class in `OmenAutoConfiguration` would need that whole class ordered after metrics, and would hit the member-class ordering problem the starter's design already avoids. `afterName` keeps Boot's metrics module optional, with no class reference.
- **`@ConditionalOnSingleCandidate`** is Boot's own pattern for metrics binders. It accepts the `@Primary` composite registry and backs off when several registries are ambiguous.
- **Connecting to `Omen`.** `OmenAutoConfiguration.omen(...)` additionally takes `ObjectProvider<MatchListener>` and passes `orderedStream()` to `OmenFactory`, which calls `builder.matchListener` for each one. The `OmenMetrics` bean is a `MatchListener`, so it is picked up like any application match listener. No ordering between the two auto-configurations is needed, because `ObjectProvider` resolves when the `Omen` bean is created, after all bean definitions are registered.
- **A user-defined `Omen` bean** gets no match listeners, consistent with notice listeners. The `OmenMetrics` bean still exists so the application can inject it and call `matchListener(omenMetrics)`. The README says so.
- **Properties.** `OmenProperties.Metrics` adds `enabled` (true) and `endpointTag` (false) under `omen.metrics`. They get field Javadoc for metadata, and `ConfigurationMetadataTest` gains the keys.
- **Dependencies:**
  - `api(project(":omen-micrometer"))`. That artifact brings only `omen-core`, so the starter adds no metrics library.
  - `compileOnly(libs.micrometer.core)`.
  - Test-only: `spring-boot-micrometer-metrics`, for the registry auto-configuration in `ApplicationContextRunner`.
  - `verifyRuntimeDependencies` allows `:omen-micrometer` as well.
- **Alternative: the starter keeps `omen-micrometer` compileOnly, so users add it themselves.** Rejected. The request is that metrics register automatically "when Micrometer and a MeterRegistry are present", and almost every Boot application has them through Actuator. The jar costs a few KB and has no transitive dependencies.

### Tests
- **Core** (`omen-core`, new `MatchListenerTest`): "Repeats still reach match listeners", "Every match is delivered", "Called before notice listeners", "Strict mode", "No match", "Throwing match listener" (JUL capture, one WARN across two calls). Existing tests stay green.
- **`omen-micrometer`** (`SimpleMeterRegistry`): every `micrometer-metrics` scenario. For "Failing registry", a `SimpleMeterRegistry` subclass whose counters throw is registered next to a notice listener and a JUL handler.
- **Starter:**
  - An `ApplicationContextRunner` with `OmenAutoConfiguration`, `OmenMetricsAutoConfiguration`, Boot's `MetricsAutoConfiguration`, `SimpleMetricsExportAutoConfiguration` and `CompositeMeterRegistryAutoConfiguration`, plus the `RestClient` auto-configuration for the end-to-end scenario.
  - `FilteredClassLoader("io.micrometer")` covers "Micrometer absent". Leaving out the Boot metrics auto-configurations covers "No meter registry".

### README
A *Metrics* section after *Spring Boot* contains:
- the dependency line;
- three lines of plain Java (`Omen.builder()...matchListener(new OmenMetrics(registry))`);
- one sentence on what is counted;
- the tag table, and the opt-in for the endpoint tag with a cardinality warning and a pointer to `MeterFilter`;
- one paragraph on Spring Boot: a clear note that metrics turn on automatically for starter users who have a `MeterRegistry` bean, and that `omen.metrics.enabled=false` opts out; `omen.metrics.endpoint-tag`; wiring for a user-defined `Omen`.

*Requirements* gains "`omen-micrometer`: Micrometer 1.x, built and tested against 1.18".

## Risks / Trade-offs

- [Risk] Match listeners run before logging and notice listeners, so a slow registry delays them. → `Counter.increment()` is a lock-free add in every standard registry. Documented as "keep match listeners fast".
- [Risk] The `host` tag can still be high-cardinality in applications that call many hosts, for example multi-tenant base URLs. → It is the tag the request asks for and is bounded by the hosts actually called. The README points to `MeterFilter.maximumAllowableTags` and `MeterFilter.ignoreTags("host")`.
- [Risk] With the endpoint tag enabled, a custom `EndpointKeyFunction` that does not normalize paths produces one series per URL. → Opt-in, with the warning in its Javadoc and the README.
- [Risk] The starter compiles against Micrometer 1.18 and tests only that. Older 1.x registries work in principle, since only `Counter.builder` and `MeterRegistry` are used, but that is not tested. → The README states the tested version.
- [Trade-off] A repeat's notice is indistinguishable from the first one at the listener. → Fine for counting. A "suppressed" flag can be added later through a new default method on `MatchListener` without breaking implementers.
- [Trade-off] `omen.matches` is higher than the number of logged notices for any `once` rule, which can surprise someone comparing the metric with the logs. → The counter description and the README state the counting rule.

## Migration Plan

Additive. Existing `NoticeListener`s, logs and returned notices behave exactly as before. In 0.3.0, starter users who have a `MeterRegistry` start getting `omen.matches` with no action; `omen.metrics.enabled=false` restores the previous state. Releasing follows `RELEASING.md`, and the fifth artifact joins the same Central deployment.
