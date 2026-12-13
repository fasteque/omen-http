# Omen

[![Build](https://github.com/fasteque/omen-http/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/fasteque/omen-http/actions/workflows/build.yml)

Omen watches HTTP response headers and warns you before your API dependencies break.

**Status:** early release (0.x). The API may still change.

## Why

APIs announce end of life with the `Deprecation` ([RFC 9745](https://www.rfc-editor.org/rfc/rfc9745)) and `Sunset` ([RFC 8594](https://www.rfc-editor.org/rfc/rfc8594)) headers, but almost no client looks at them. The first sign of trouble is the day the endpoint stops answering.

Omen notices these headers on every response and warns you once per endpoint, without changing anything about the call. The same rule engine handles rate limits and any custom header you care about.

## Install

Add one artifact: `omen-okhttp` for OkHttp, Retrofit and OpenAPI-generated clients, `omen-spring` for RestClient, RestTemplate and WebClient, or `omen-core` alone to write your own adapter. Each adapter already brings in `omen-core`.

Gradle (Kotlin DSL):

```kotlin
implementation("ch.fasteque.omen:omen-okhttp:0.2.0") // or omen-spring, or omen-core
```

Maven:

```xml
<dependency>
    <groupId>ch.fasteque.omen</groupId>
    <artifactId>omen-okhttp</artifactId> <!-- or omen-spring, omen-core -->
    <version>0.2.0</version>
</dependency>
```

`omen-okhttp` depends on OkHttp 5. `omen-spring` does not bring Spring with it: it uses the Spring version your application already has.

In a Spring Boot 4 application, add `omen-spring-boot-starter` instead: it configures Omen from `application.yml` and registers it on your clients, with no code (see [Spring Boot](#spring-boot)).

## Quick start

Build one `Omen` instance and register it with your client.

**OkHttp**

```java
import ch.fasteque.omen.Omen;
import ch.fasteque.omen.okhttp.OmenInterceptor;
import ch.fasteque.omen.preset.Presets;
import okhttp3.OkHttpClient;

Omen omen = Omen.builder()
    .preset(Presets.deprecation())
    .preset(Presets.rateLimit())
    .build();

OkHttpClient client = new OkHttpClient.Builder()
    .addInterceptor(new OmenInterceptor(omen))
    .build();
```

**Spring RestClient** (the same interceptor works for `RestTemplate`)

```java
import ch.fasteque.omen.spring.OmenClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

RestClient restClient = RestClient.builder()
    .requestInterceptor(new OmenClientHttpRequestInterceptor(omen))
    .build();
```

**Spring WebClient**

```java
import ch.fasteque.omen.spring.OmenExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;

WebClient webClient = WebClient.builder()
    .filter(new OmenExchangeFilterFunction(omen))
    .build();
```

Notices are logged through `System.Logger` (logger `ch.fasteque.omen`), so they reach SLF4J or Log4j when a bridge is on the classpath. To handle them in code as well, register a listener with `.listener(notice -> ...)` on the builder (see [Custom rules](#custom-rules)). To count every match, repeats included, use `.matchListener(...)` (see [Metrics](#metrics)).

For a runnable example, see [omen-demo](https://github.com/fasteque/omen-demo).

## Spring Boot

```kotlin
implementation("ch.fasteque.omen:omen-spring-boot-starter:0.2.0")
```

The starter creates an `Omen` bean and registers it on every `RestClient`, `RestTemplate` and `WebClient` built from Spring Boot's builders (`RestClient.Builder`, `RestTemplateBuilder`, `WebClient.Builder`). With no configuration it runs the deprecation preset. Everything else is set in `application.yml`; your IDE completes the `omen.*` keys:

```yaml
omen:
  deprecation:
    sunset-within: 60d     # ERROR from 60 days before the Sunset date (default 30d)
  rate-limit:
    enabled: true          # off by default: it warns on every response below the threshold
    below: 50
    once: true             # warn once per endpoint instead
  strict:
    enabled: false         # set to true in tests: a WARN or ERROR notice fails the call
  rules:
    retirement:            # the rule id
      header: X-Api-Retirement
      branches:            # the first branch that matches wins
        - date-within: 14d
          level: error
        - present: true
          level: info
```

A branch sets one condition (`present`, `equals`, `matches`, `date-within`, `date-in-past` or `below`), a `level`, and `once: false` to warn on every response. An invalid rule stops the application at startup with a message naming the property.

`matches` is a full match on the header value, like `whenMatches` (see [Custom rules](#custom-rules)).

- `NoticeListener` beans receive every notice, in `@Order` order. `MatchListener` beans receive every match, including repeats (see [Metrics](#metrics)).
- **Metrics turn on automatically** when your application has a Micrometer `MeterRegistry` bean, as any application with Spring Boot Actuator does: the `omen.matches` counter appears with no configuration. Set `omen.metrics.enabled=false` to opt out.
- To configure Omen in code instead, define your own `Omen` bean. The starter then uses it as-is and ignores the `omen.*` properties. With several `Omen` beans, mark one `@Primary`.
- `omen.enabled=false` switches the starter off.
- Only clients built from Spring Boot's builders are covered. For OkHttp, register `new OmenInterceptor(omen)` with the `Omen` bean yourself. For Spring clients built another way, register the adapters from [Quick start](#quick-start). If you already register Omen's adapters on Spring Boot's builders by hand, remove that code when you add the starter, or each response is evaluated twice.

## Metrics

> New in 0.3.0, not released yet.

`omen-micrometer` counts every rule match in Micrometer, so you can graph and alert on how often your application still calls a deprecated or rate-limited API. It does not bring Micrometer with it: it uses the version your application already has.

```kotlin
implementation("ch.fasteque.omen:omen-micrometer:0.3.0")
```

```java
Omen omen = Omen.builder()
    .preset(Presets.deprecation())
    .matchListener(new OmenMetrics(meterRegistry))
    .build();
```

The counter `omen.matches` goes up by one for every rule that matches a response, including the repeats that `once` keeps out of the logs. A deprecated endpoint is logged once, but the counter shows every call to it.

| Tag | Value |
|---|---|
| `rule` | the rule id, such as `deprecation` |
| `level` | `debug`, `info`, `warn` or `error` |
| `host` | the request host, or `none` |

The request path is not a tag by default, because every endpoint would become its own series. To add it, use `OmenMetrics.builder(meterRegistry).endpointTag(true).build()`: the `endpoint` tag holds the normalized endpoint, such as `GET api.example.com/v1/users/{id}`. If you call many hosts or endpoints, limit the series with a Micrometer `MeterFilter`, for example `MeterFilter.maximumAllowableTags`.

**Spring Boot:** the starter includes `omen-micrometer`. When your application has a `MeterRegistry` bean, metrics turn on automatically with no configuration; set `omen.metrics.enabled=false` to opt out, or `omen.metrics.endpoint-tag=true` to add the endpoint tag. If you define your own `Omen` bean, inject the `OmenMetrics` bean and add it with `.matchListener(omenMetrics)`.

To count matches in code without Micrometer, register any `MatchListener` with `.matchListener(notice -> ...)`.

## Presets

| Preset | Reads | Default behaviour |
|---|---|---|
| `Presets.deprecation()` | `Deprecation`, `Sunset`, `Link` | ERROR once when the sunset is within 30 days or has passed; WARN once when the API is deprecated now; INFO once when deprecation or sunset is announced for later |
| `Presets.rateLimit()` | `RateLimit`, `RateLimit-Remaining`, `X-RateLimit-Remaining` | WARN on every response whose remaining quota is below 10 |

`Deprecation` is accepted as an RFC 9745 date (`@1688169599`), an HTTP-date, or `true`. Links with `rel="successor-version"`, `rel="deprecation"` or `rel="sunset"` are added to the notice.

Both presets can be tuned:

```java
Omen omen = Omen.builder()
    .preset(Presets.deprecation().sunsetWithin(Duration.ofDays(90)))
    .preset(Presets.rateLimit().below(50).once())
    .build();
```

## Custom rules

A rule watches one header: when a condition holds, it logs at a level. Several `when...` branches on one rule escalate: the first one that holds wins.

```java
Omen omen = Omen.builder()
    .rule(Rule.header("X-Api-Retirement")
        .whenDateInPast().log(Level.ERROR)
        .whenDateWithin(Duration.ofDays(30)).log(Level.WARN)
        .whenPresent().log(Level.INFO))
    .listener(notice -> System.out.println(notice.ruleId() + ": " + notice.message()))
    .build();
```

Conditions: `whenPresent()`, `whenEquals(String)`, `whenMatches(regex)`, `whenDateWithin(Duration)`, `whenDateInPast()`, `whenBelow(long)`.

`whenMatches` is a full match: the whole header value, trimmed, must match the pattern. `whenMatches("v1\\..*")` matches `v1.2` but not `api-v1.2`; to match anywhere in the value, use `whenMatches(".*v1\\..*")`.

Each branch warns `once()` per endpoint by default; add `.always()` to warn on every response. Header names are matched case-insensitively.

## Strict mode for tests

In strict mode, a response that produces a WARN or ERROR notice fails the call instead of only logging. Turn it on in integration tests or CI so a deprecated API breaks the build, not production. Use `strict(Level.INFO)` to fail on INFO notices too.

```java
@Test
void callsNoDeprecatedApi() throws IOException {
    Omen omen = Omen.builder()
        .preset(Presets.deprecation())
        .strict()
        .build();
    OkHttpClient client = new OkHttpClient.Builder()
        .addInterceptor(new OmenInterceptor(omen))
        .build();

    // Throws OmenStrictModeIOException if the API is deprecated now or its sunset is near.
    try (Response response = client.newCall(new Request.Builder().url(apiUrl).build()).execute()) {
        assertEquals(200, response.code());
    }
}
```

How the failure surfaces:

- OkHttp: `OmenStrictModeIOException`, an `IOException`, so sync and async calls fail through OkHttp's normal path.
- RestClient and RestTemplate: `OmenStrictModeException`, thrown as-is (not wrapped in a `RestClientException`).
- WebClient: the response `Mono` fails with `OmenStrictModeException`.

Every exception carries the notices that caused it (`notices()`).

## Guarantees

- **Read-only.** Outside strict mode, Omen never changes the request, the response or the outcome of a call. It does not read the response body. A failure inside Omen is logged and ignored.
- **Warns once.** A notice is emitted once per rule, level and endpoint (`GET api.example.com/v1/users/{id}`, with numeric and UUID path segments collapsed), so logs stay quiet. A higher level, such as a sunset coming close, is still reported.
- **Malformed headers never throw.** An unparseable value is ignored, in every mode.
- **Small.** `omen-core` has zero runtime dependencies.

## Requirements

- Java 17 or newer.
- `omen-okhttp`: OkHttp 5.
- `omen-spring`: Spring Framework 7. `RestClient` and `RestTemplate` need only `spring-web`; `WebClient` also needs `spring-webflux`.
- `omen-spring-boot-starter`: Spring Boot 4.
- `omen-micrometer`: Micrometer 1.x, tested against 1.18.

## License

[Apache License 2.0](LICENSE)
