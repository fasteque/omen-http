# Design

## Context

The repository is an IntelliJ "new Gradle project" starter: a single-project `build.gradle.kts` (plugin `java`, `version = 1.0-SNAPSHOT`, JUnit BOM 6.0.0), empty `src/main` and `src/test` trees, and a Gradle 9.8.0 wrapper. No Java code exists. The only local JDK is Corretto 21, while the brief requires building with JDK 25 and targeting Java 17. Motivation and scope: see proposal.md. Behaviour: see the six specs in this change.

The brief explicitly left "exact builder API shape" open for this proposal; it is settled below because the OkHttp and Spring changes will code against it.

## Goals / Non-Goals

**Goals:**
- A build that later modules (`omen-okhttp`, `omen-spring`, ...) join by adding one `include(...)` and one plugin id.
- A small, stable public API in `ch.fasteque.omen` that adapters call with one method, and that hides parsing and de-dup internals behind JPMS.
- Deterministic tests: injected clock, an injectable log sink, no sleeps.

**Non-Goals:**
- Publishing (signing, POM metadata, Central Portal): later change.
- A general RFC 9651 structured-field parser: only the subset the presets need (lists of items with string/token bare items and integer/string/token parameters, plus `@` dates).
- The pre-list `RateLimit: limit=…, remaining=…, reset=…` dictionary form from older drafts: treated as malformed (not in the brief's list).
- User-defined arbitrary predicates: v0.1 conditions are a fixed, sealed set.
- Condition combinators (any-of/all-of): OR is expressed as several escalation branches with the same level; since the de-dup scope is rule + level + endpoint, those branches also share one `once` slot.
- `RateLimit-Policy` and percentage thresholds: deferred to v0.2; `RateLimit-Policy` is not parsed.

## Decisions

### Build layout
- `settings.gradle.kts`: `pluginManagement { includeBuild("build-logic") }`, the `org.gradle.toolchains.foojay-resolver-convention` settings plugin (so JDK 25 is auto-provisioned; required here because only JDK 21 is installed), `dependencyResolutionManagement` with `mavenCentral()` and `FAIL_ON_PROJECT_REPOS`, `include("omen-core")`.
- `build-logic/` (included build, `kotlin-dsl`) provides precompiled plugin `omen.java-library`: applies `java-library`, toolchain `JavaLanguageVersion.of(25)`, `options.release = 17`, `-Xlint:all -Werror`, sources and javadoc jars, JUnit Platform for tests, copies root `LICENSE` into every jar's `META-INF/`.
- `gradle/libs.versions.toml`: JUnit BOM (keep 6.0.0 from the starter), AssertJ (test only). `gradle.properties`: `group=ch.fasteque.omen`, `version=0.1.0-SNAPSHOT` (replacing `1.0-SNAPSHOT`, which does not fit a v0.1 library).
- Directory name = artifact name (`omen-core/`), not `core/`: avoids a `project.name` → `archivesName` remapping and matches the user's wording.
- Root `build.gradle.kts` keeps no plugins; root `src/` is deleted.
- `omen-core` adds a `verifyNoRuntimeDependencies` task wired into `check` that fails if `runtimeClasspath` resolves any external artifact (enforces library-build spec).
- Alternative considered: `buildSrc`. Rejected: included build is the Gradle-recommended pattern and does not invalidate the whole build on change.

### Packages and module
- `ch.fasteque.omen` (exported): `Omen`, `Omen.Builder`, `ResponseInfo`, `Rule`, `RuleSource`, `Condition`, `Conditions`, `Level`, `Notice`, `NoticeListener`, `EndpointKeyFunction`, `OmenStrictModeException`.
- `ch.fasteque.omen.preset` (exported): `Presets`, `DeprecationPreset`, `RateLimitPreset`.
- `ch.fasteque.omen.internal.*` (not exported): `parse` (HTTP-date, structured fields, `Link`), `dedup` (seen-key store), `log` (log sink, once-only diagnostics), `eval` (rule evaluator SPI used by header rules and presets).
- `module-info.java`: `module ch.fasteque.omen { exports ch.fasteque.omen; exports ch.fasteque.omen.preset; }` (`java.base` only; `System.Logger` lives there).

### Public API shape
```java
Omen omen = Omen.builder()
    .preset(Presets.deprecation())                       // RuleSource
    .preset(Presets.rateLimit().below(10))
    .rule(Rule.header("X-Api-Warn").whenPresent().log(Level.WARN).once())
    .rule(Rule.header("Sunset").id("sunset")
        .whenDateWithin(Duration.ofDays(30)).log(Level.ERROR)       // OR = two branches,
        .whenDateInPast().log(Level.ERROR)                          // same level
        .when(Conditions.present()).log(Level.WARN).always())       // once is the default
    .listener(notice -> { /* custom handling */ })
    .clock(clock).keyFunction(EndpointKeyFunction.defaultFunction()).maxDedupKeys(10_000)
    .strict()            // minimum WARN; strict(Level.DEBUG) fails on any match; default off
    .logging(true)
    .build();

List<Notice> notices = omen.evaluate(new ResponseInfo("GET", uri, 200, headers));
```
- `RuleSource { Rule toRule(); }` is implemented by `Rule`, every rule-builder stage that can complete a rule, and both presets. This lets the brief's example compile without `.build()` while keeping `Rule` itself immutable. `rule(...)` and `preset(...)` are aliases; two names read better.
- Rule builder stages: `Rule.header(name)` → `[id(..)] when(cond) | whenPresent() | whenEquals(s) | whenMatches(regex) | whenDateWithin(Duration) | whenDateInPast() | whenBelow(long)` → `log(Level)` → optional `always()` (or explicit `once()`, the default), then another `when…` (next escalation branch), `listener(..)`, or done. `log(Level)` is mandatory per branch, so a branch always has a level.
- `Condition` is a sealed interface whose implementations are records created through `Conditions`; equals/hash make rules comparable in tests.
- `ResponseInfo` is a record; its compact constructor copies headers into an immutable, case-insensitive (`TreeMap(String.CASE_INSENSITIVE_ORDER)`) map, so the caller's map is never touched and lookups are case-insensitive. Null values are rejected with `NullPointerException` (configuration-style misuse by adapter authors, not header content).
- `Notice` is a record (fields per rule-actions spec); `attributes` is an unmodifiable `Map<String,String>` with insertion order.
- `Level` is Omen's own enum (DEBUG, INFO, WARN, ERROR) with a mapping to `System.Logger.Level`, so users are not forced to import `System.Logger.Level` and adapters can later map to Micrometer tags.
- Alternative considered: accept `Map<String, List<String>>` directly on `evaluate`. Rejected: a record leaves room to add fields (e.g. request headers in a later version) without breaking adapters.

### Evaluation pipeline
For each rule in order: evaluator returns the first matching branch (or none) → build `Notice` → strict-mode check → de-dup check for `once` → log (unless logging disabled or the notice will fail in strict mode) → instance listeners then rule listeners, each in its own try/catch. After all rules, if strict mode collected failing notices, throw `OmenStrictModeException(notices)`. Each rule's evaluation is wrapped in a catch of `RuntimeException` so an internal bug degrades to one WARN, never a failed HTTP call (rule-actions spec "Read-only outside strict mode"). Configuration errors (invalid regex, duplicate id, bound ≤ 0) are thrown from builders, never from `evaluate`.

### Presets as evaluators, not condition chains
Both presets implement the internal evaluator directly instead of being expressed with public conditions, because they read several headers (`Deprecation` + `Sunset` + `Link`; three remaining-quota sources) and add computed attributes. They still produce branches with level and once/always, so de-dup and strict mode treat them like any rule.

### Defaults where the brief is silent (recorded assumptions)
- Branch default is `once`; `always` is opt-in.
- Deprecation preset: INFO, WARN and ERROR are all `once`; the ERROR branch can be made `always` via `DeprecationPreset.sunsetAlways()`. A `Sunset` alone beyond the window yields INFO once (announcement, like a future deprecation).
- Rate-limit preset: WARN `always` by default, the one exception to the `once` default (quota recovers and drops again, so once-per-process would hide later exhaustion); absolute threshold only, default 10; `below(n)`, `once()` and `level(..)` available.
- Strict mode: global builder flag, minimum level WARN by default, so the deprecation preset's INFO (future deprecation, far-off sunset) does not fail builds; `strict(Level.DEBUG)` fails on any match. Failing notices are delivered to listeners but not logged, and `once` is ignored for them.
- "Once" means once per Omen instance (normally one per process), as the de-dup store lives in the instance.
- De-dup scope includes the branch level, so escalation from WARN to ERROR is never suppressed by an earlier WARN.

### De-dup store
`ConcurrentHashMap.newKeySet()` of `ruleId|level|endpointKey`; `add` gives atomic first-occurrence. On overflow (`size() > max` after an add) a lock-guarded path clears the set and re-adds the current key. Alternatives: LRU via `synchronized LinkedHashMap` (global lock on the hot path) or Caffeine (a runtime dependency, forbidden). Clear-on-overflow keeps the hot path lock-free and memory bounded; the cost is occasional repeat notices, which the spec accepts. Malformed-header and listener-failure diagnostics use a second store of the same type, so they are also bounded.

### Parsing
- HTTP-date: IMF-fixdate first (`EEE, dd MMM yyyy HH:mm:ss 'GMT'`, `Locale.US`, strict resolver), then RFC 850 (`EEEE, dd-MMM-yy …`, two-digit year interpreted per RFC 9110 §5.6.7: more than 50 years in the future means previous century), then asctime (`EEE MMM ppd HH:mm:ss yyyy`). Parsers return `Optional`, never throw.
- Structured-field date `@<integer>` for `Deprecation` and generic date conditions.
- `Link`: hand-written tokenizer splitting on commas outside `<…>` and quoted strings, parsing `rel` as a space-separated, case-insensitive list, resolving targets with `URI.resolve` against the request URI.
- Logging diagnostics include the rule id, header name and endpoint key, but not full header values beyond 200 characters (avoid log flooding from hostile servers).

### Testing approach
JUnit Jupiter + AssertJ. Tests live in the same packages as the code (Gradle patches them into the module). Logging is asserted through a package-private builder hook that swaps the internal log sink for a recording one; one test checks that the default sink targets `System.getLogger("ch.fasteque.omen")` and the level mapping. Clock is `Clock.fixed(...)`. Concurrency scenarios use a `CountDownLatch` start gate with 16 threads. Parser tests use the RFC 9745, RFC 8594, RFC 8288 and IETF RateLimit draft examples plus malformed corpora (empty, whitespace, wrong month, `@` without digits, overflowing integers, unterminated `<`).

## Risks / Trade-offs

- [The IETF RateLimit header draft may change again before it becomes an RFC] → keep the RateLimit parser isolated in `internal.parse`; unknown parameters are ignored rather than failing.
- [Rate-limit WARN defaults to `always` and can be noisy while quota stays low] → one call away from `once()`; documented in Javadoc as the exception to the `once` default.
- [Clear-on-overflow re-emits notices after 10,000 distinct keys] → bound is configurable; DEBUG record on clear makes it observable.
- [`-Werror` with `-Xlint:all` can break the build on JDK upgrades] → acceptable for a small library; specific lints can be suppressed in the convention plugin.
- [Foojay resolver needs network on first build] → one-time download; developers with a local JDK 25 are unaffected.
- [Default endpoint key could collapse distinct endpoints whose path segments are numeric by design (e.g. `/v1/2024/report`)] → pluggable key function.
- [JPMS module name `ch.fasteque.omen` equals the base package; adapters will need distinct module names] → adapters use `ch.fasteque.omen.okhttp` / `ch.fasteque.omen.spring`.

## Migration Plan

Not applicable: first code in the repository, nothing published. Rollback is reverting the change.

## Open Questions

- Exact AssertJ and foojay-resolver versions: pick the latest stable at implementation time.
