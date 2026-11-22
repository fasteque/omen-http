# Omen: project brief

## Goal
A small open-source Java library that watches HTTP **response headers** on the client side and reacts to them with configurable rules (log, warn once, escalate, callback, fail in tests).

Starting use case: APIs signal end of life with the `Deprecation` (RFC 9745) and `Sunset` (RFC 8594) headers, but almost no client does anything with them. Teams keep re-implementing one-off interceptors inside their SDKs. Omen makes this reusable and generic, so any header (standard or custom) can be watched.

## Positioning
- Logging interceptors log all headers, with no conditions.
- OpenTelemetry can capture headers onto traces, but does not react.
- Micrometer/Spring observations need custom code per header.
- Omen adds the **rule layer**: condition, warn-once, escalation, actions, presets.

## Core concept
A rule = **match** (which header) -> **condition** (when to act) -> **action** (what to do).

Conditions (fixed set in v0.1):
- header present
- value equals / matches regex
- parsed date is within N days / is in the past
- parsed number is below N

Actions:
- log at a configurable level (`always` or `once` per endpoint per process)
- call a user-supplied listener (callback)
- strict mode: when a rule matches, throw an exception instead of logging (meant for integration tests / CI)

Escalation: the same rule can map different conditions to different levels (e.g. WARN when deprecated, ERROR when sunset is within 30 days or passed).

## Presets (v0.1)
1. **Deprecation/Sunset**
   - `Deprecation`: accept RFC 9745 structured-field date (`@1688169599`), HTTP-date (seen in practice), and legacy `true`.
   - `Sunset`: HTTP-date.
   - `Link`: extract `rel="deprecation"`, `rel="sunset"`, `rel="successor-version"`.
   - Default: INFO once when the deprecation date is in the future; WARN once when deprecated; ERROR when sunset within 30 days or passed.
2. **Rate limit nearly exhausted**
   - Understand `X-RateLimit-Remaining`, `RateLimit-Remaining` (earlier IETF drafts), and the newer combined `RateLimit` + `RateLimit-Policy` format (current IETF draft).
   - Default: WARN when remaining below a configurable threshold.

Custom headers: users define their own rules, no preset needed.

## Example API (indicative, not final)
```java
Omen omen = Omen.builder()
    .preset(Presets.deprecation())
    .preset(Presets.rateLimit().below(10))
    .rule(Rule.header("X-Api-Warn")
        .whenPresent()
        .log(Level.WARN).once())
    .listener(notice -> { /* custom handling */ })
    .build();
```

## Design decisions
- Target Java 17 (`release = 17`); built with JDK 25 via Gradle toolchain. Gradle (Kotlin DSL), multi-module.
- Name: **Omen**. Repository: `omen-http` (plain "omen" is crowded in search: HP gaming brand, a password cracker).
- Maven group: `ch.fasteque.omen`. Artifacts: `omen-core`, `omen-okhttp`, `omen-spring` (later `omen-micrometer`, `omen-spring-boot-starter`, `omen-ktor`).
- Java package: `ch.fasteque.omen`. License: Apache 2.0.
- `core` has **zero runtime dependencies**. Logging via `System.Logger` (bridges to SLF4J/Log4j when present).
- Malformed headers never throw, in any mode: log once at DEBUG and continue.
- Outside strict mode, Omen never alters the request, the response, or the call outcome. Read-only.
- Header name matching is case-insensitive.
- Thread-safe. Warn-once de-duplication via a concurrent map.
- De-duplication key: method + host + normalized path. Default normalization collapses numeric and UUID path segments to `{id}`; the key function is pluggable.
- De-dup map is bounded (configurable max size, default 10,000 keys).
- Clock is injectable (testable date conditions).

## Modules
| Module | v0.1 | Content |
|---|---|---|
| `core` | yes | Rule model, conditions, actions, presets, parser, de-dup, strict mode |
| `okhttp` | yes | OkHttp `Interceptor` (also covers Retrofit and OpenAPI-generated clients) |
| `spring` | yes | `ClientHttpRequestInterceptor` (RestTemplate, RestClient) and `ExchangeFilterFunction` (WebClient). One module; `spring-web` and `spring-webflux` are both optional (`compileOnly`) dependencies |
| `micrometer` | v0.2 | Counters per rule |
| `spring-boot-starter` | v0.2 | Auto-configuration, rules in `application.yml` |
| `ktor` | v0.3 | Ktor client plugin |

## Testing
- Unit tests for parsers using RFC examples plus malformed input.
- OkHttp `MockWebServer` for the OkHttp adapter.
- Spring `MockRestServiceServer` / MockWebServer for the Spring adapters.

## Out of scope
- Server-side header generation.
- Request header manipulation.
- Spec/OpenAPI linting.
- Any UI.

## Open questions
- Exact builder API shape (to settle during the first OpenSpec proposal).
- Maven Central publishing via Sonatype Central Portal: verify current process before release.
