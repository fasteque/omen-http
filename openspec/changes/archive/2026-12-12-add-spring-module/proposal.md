# Proposal

## Why

Spring applications call HTTP APIs through `RestTemplate`, `RestClient` and `WebClient`, none of which run on OkHttp by default. The brief lists `omen-spring` as the second v0.1 adapter, so that Spring users get Omen's header rules by adding one interceptor or filter, not by hand-writing one per client.

## What Changes

- New Gradle subproject and published artifact `ch.fasteque.omen:omen-spring` (package and JPMS module `ch.fasteque.omen.spring`), applying the shared `omen.java-library` conventions.
- New public class `OmenClientHttpRequestInterceptor` (a Spring `ClientHttpRequestInterceptor`) for `RestTemplate` and `RestClient`.
- New public class `OmenExchangeFilterFunction` (a Spring `ExchangeFilterFunction`) for `WebClient`.
- Both build a `ResponseInfo` (request method and URI, status code, all response headers) from every response and call `Omen.evaluate`.
- One module for both stacks. `spring-web` and `spring-webflux` are optional (`compileOnly`) dependencies, so the module brings no Spring version of its own. A `RestTemplate`/`RestClient` user needs no WebFlux or Reactor on the classpath.
- Outside strict mode both are read-only, like `omen-okhttp`: the request goes through unchanged, the same response comes back with its body unread, and they never throw or change a call's outcome.
- In strict mode, a failing response is released and Omen's own `OmenStrictModeException` is rethrown unchanged: thrown directly by `RestTemplate`/`RestClient`, and signalled as the `Mono`'s error for `WebClient`.
  - This differs from `omen-okhttp` on purpose. OkHttp needed an `IOException` for its async calls. Spring would turn an `IOException` into `ResourceAccessException`, which retry setups commonly retry.
- Tests: `RestTemplate` and `RestClient` with `MockRestServiceServer`, `WebClient` with OkHttp `MockWebServer` through Spring's JDK HTTP client connector.
- Built and tested against Spring Framework 7.x only. 6.x is not tested or promised.

Out of scope: Spring Boot auto-configuration and `application.yml` rules (the `omen-spring-boot-starter`, v0.2), Micrometer, the reactive `ClientHttpConnector` level, `HttpExchange` interface clients beyond what their underlying `RestClient`/`WebClient` already covers, and any change to `omen-core` or `omen-okhttp`.

## Capabilities

### New Capabilities
- `spring-adapter`: How Omen plugs into Spring's HTTP clients (`RestTemplate`, `RestClient`, `WebClient`): which data from a call reaches `Omen.evaluate`, the read-only guarantee outside strict mode, how strict-mode failures surface, and that each client stack works without the other's dependencies.

### Modified Capabilities
- `library-build`: The library subprojects now include `omen-spring`, and the Java 17 and license requirements name it too. New requirements set its coordinates and JPMS module name, and its published dependencies (`omen-core` only; Spring stays optional and supplied by the user).

## Impact

- Build: `settings.gradle.kts` gains `include("omen-spring")`. `gradle/libs.versions.toml` gains a Spring Framework version with `spring-web`, `spring-webflux` and `spring-test`.
- New code: `omen-spring/` with the two adapters, `module-info.java`, `package-info.java` and tests.
- Dependencies: `omen-spring` exposes `omen-core` to consumers. Spring and Reactor are not published dependencies, so users bring their own.
- Public API: new package `ch.fasteque.omen.spring`. No change to `ch.fasteque.omen` or `ch.fasteque.omen.okhttp`.
