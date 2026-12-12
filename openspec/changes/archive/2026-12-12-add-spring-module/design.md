# Design

## Context

`omen-core` gives adapters `new ResponseInfo(method, uri, status, headers)` and `Omen.evaluate(ResponseInfo)`. Outside strict mode `evaluate` never throws, because listener and rule failures are contained in core. In strict mode it throws `OmenStrictModeException`, a `RuntimeException`. `omen-okhttp` (archived change `2026-12-12-add-okhttp-module`) set the adapter pattern this change follows:
- a public constructor taking `Omen`;
- a package-private `Consumer<ResponseInfo>` test seam;
- the same response instance returned;
- adapter-side `RuntimeException`s logged once at WARNING on `System.getLogger("ch.fasteque.omen")`;
- the response released before a strict failure surfaces.

Facts checked against Spring Framework 7.1.0, the latest release:
- No Spring jar ships a `module-info`. All are automatic modules: `spring.core`, `spring.web`, `spring.webflux`, and Reactor's `reactor.core`.
- `HttpHeaders` no longer implements `MultiValueMap` in 7.x. It declares `forEach(BiConsumer<String, List<String>>)` and `headerSet()`.
- `RestTemplate.doExecute` and `DefaultRestClient` catch only `IOException` around the exchange and turn it into `ResourceAccessException`. A `RuntimeException` from an interceptor propagates unchanged. This is why strict mode rethrows Omen's exception as-is (user decision; see proposal).
- `ClientHttpResponse.getStatusCode()` declares `IOException`.
- `ClientResponse` offers `statusCode()`, `headers().asHttpHeaders()` and `releaseBody()`.

## Goals / Non-Goals

**Goals:**
- One registration per client: `RestTemplate.getInterceptors().add(...)`, `RestClient.builder().requestInterceptor(...)`, `WebClient.builder().filter(...)`.
- A `RestTemplate`/`RestClient` user never needs WebFlux or Reactor on the classpath, which tests check with an isolated class loader.
- The same observable read-only guarantee as `omen-okhttp`, checked by object identity and byte comparison.

**Non-Goals:**
- Spring Boot auto-configuration, `@Bean` customizers (`RestClientCustomizer`, `WebClientCustomizer`) and properties-based rules: `omen-spring-boot-starter`, v0.2.
- Supporting or testing Spring 6.x. The code happens to use no 7-only API, but nothing is promised.
- Evaluating request headers or response bodies, or the reactive connector level (`ClientHttpConnector`).

## Decisions

### Module and dependencies
- New subproject `omen-spring/`, `include("omen-spring")`, applying `omen.java-library`.
- `api(project(":omen-core"))`. `compileOnly(libs.spring.web)` and `compileOnly(libs.spring.webflux)`; the second also brings `reactor-core` and `spring-core` onto the compile classpath.
  - Alternative considered: Gradle feature variants (`registerFeature("webflux")`), which publish the Spring artifacts as optional dependencies in the POM. Rejected for v0.1: the brief asks for `compileOnly`, and users of this module already manage their Spring version, typically through Spring Boot's BOM.
- Catalog: one `spring = "7.1.0"` version ref (latest stable at implementation time) for `spring-web`, `spring-webflux` and `spring-test`.
- Tests:
  - `spring-web`, `spring-webflux` and `spring-test` (for `MockRestServiceServer`), plus JUnit, AssertJ, `mockwebserver3` and `mockwebserver3-junit5`, all test-scoped.
  - `WebClient` uses Spring's `JdkClientHttpConnector` (`java.net.http`), so neither Reactor Netty nor any other connector library is needed.

### JPMS
```java
module ch.fasteque.omen.spring {
    requires transitive ch.fasteque.omen;
    requires static spring.core;      // only if a used signature needs it
    requires static spring.web;
    requires static spring.webflux;
    requires static reactor.core;
    exports ch.fasteque.omen.spring;
}
```
- `requires static` matches `compileOnly`: the modules are needed at compile time and optional at run time.
- The Spring modules are automatic modules, so `-Xlint:all -Werror` fails on `requires-automatic`. The adapters' public signatures also use `spring.web` types without `requires transitive`, which fails the `exports` lint. Consumers that use an adapter require the Spring modules themselves (see the library-build scenario), so `omen-spring`'s `JavaCompile` disables exactly these two keys (`-Xlint:-requires-automatic`, `-Xlint:-exports`), found during implementation. The convention plugin stays strict. `requires static transitive` was rejected: it would need a third exception (`requires-transitive-automatic`) for no gain. Alternative: no `module-info` plus an `Automatic-Module-Name`. Rejected for consistency with the other modules and to keep `requires transitive ch.fasteque.omen`.

### Public API
- `public final class OmenClientHttpRequestInterceptor implements ClientHttpRequestInterceptor`, with `public OmenClientHttpRequestInterceptor(Omen omen)`.
- `public final class OmenExchangeFilterFunction implements ExchangeFilterFunction`, with `public OmenExchangeFilterFunction(Omen omen)`.
- Both are immutable and thread-safe, and can be shared across clients. Each has a package-private `Consumer<ResponseInfo>` seam constructor.
- No new exception type: strict failures are Omen's `OmenStrictModeException` (user decision).
- Package-private `SpringResponses` helper converting `HttpHeaders` into a header map. Its signatures reference only `spring-web` and core types, never WebFlux or Reactor, so the blocking adapter's class graph stays free of reactive types.

### Blocking flow
```java
ClientHttpResponse response = execution.execute(request, body);   // request and body untouched
try {
    evaluator.accept(new ResponseInfo(request.getMethod().name(), request.getURI(),
            response.getStatusCode().value(), SpringResponses.headers(response.getHeaders())));
} catch (OmenStrictModeException e) {
    response.close();
    throw e;                                      // RuntimeException: not wrapped by RestTemplate/RestClient
} catch (IOException | RuntimeException e) {
    warnOnce(e);                                  // includes a status that cannot be read: never fail the call here
}
return response;                                  // same instance, body unread
```
- `IOException`s from `execution.execute` propagate as-is, so the client turns them into `ResourceAccessException` exactly as it would without the adapter.
- The adapter runs before `RestTemplate`'s `ResponseErrorHandler` and `RestClient`'s status handlers. A 4xx/5xx response is evaluated, then the client fails as usual. In strict mode Omen's exception wins, because it is thrown first.
- Headers: `HttpHeaders.forEach` into a `LinkedHashMap<String, List<String>>`, which keeps order and repeats. `ResponseInfo` copies the map and merges case-insensitively.

### Reactive flow
```java
return next.exchange(request).flatMap(response -> {
    try {
        evaluator.accept(new ResponseInfo(request.method().name(), request.url(),
                response.statusCode().value(), SpringResponses.headers(response.headers().asHttpHeaders())));
    } catch (OmenStrictModeException e) {
        return response.releaseBody().then(Mono.error(e));   // release, then signal; never throw from filter()
    } catch (RuntimeException e) {
        warnOnce(e);
    }
    return Mono.just(response);                              // same instance
});
```
- `next.exchange` is lazy, so each subscription is one exchange and one evaluation.
- Evaluation runs on the connector's thread. Omen itself does not block. Listeners do run there, though, so the Javadoc warns against blocking listeners with `WebClient`.

### Testing approach
JUnit Jupiter + AssertJ, tests in package `ch.fasteque.omen.spring`. Omen is built through the public builder with a fixed clock, `logging(false)` and an instance listener.
- **Blocking**
  - `MockRestServiceServer.bindTo(restTemplate)` and `bindTo(restClientBuilder)`. Interceptors run around the mock request factory.
  - Headers come from `withSuccess(...).header(name, values...)`, and the I/O failure from `withException(new SocketTimeoutException())`.
  - Request identity is checked with server expectations (`method`, `requestTo`, `header`, `content().string`), run with and without the adapter.
  - Same-instance and close checks use capturing interceptors before and after the adapter. The inner one returns a delegating `ClientHttpResponse` that records `close()`.
- **Reactive**
  - `WebClient` with `JdkClientHttpConnector` against `mockwebserver3`. Results come from `block()`, which rethrows runtime exceptions unchanged.
  - Same-instance and release checks use capturing filters. The inner one wraps the response in `ClientResponseWrapper`, overriding `releaseBody()` to record the call.
  - The I/O failure is a close-socket effect, compared with a client without the adapter.
- **Internal failure**: the seam with a throwing evaluator, plus a `java.util.logging.Handler` on `ch.fasteque.omen`. Assert one WARNING across two calls, as in `omen-okhttp`.
- **Stack independence**
  - A `URLClassLoader` over the test runtime classpath minus the `spring-webflux` and `reactor-core` jars, with the platform class loader as parent.
  - It loads a test helper `IsolatedRestTemplateCheck implements Callable<Integer>` that builds Omen, `RestTemplate`, `MockRestServiceServer` and the blocking adapter, makes one call, and returns the notice count. The result crosses the loader boundary as `Integer`.
  - A sanity assertion checks that `OmenExchangeFilterFunction` does fail to link in that loader, which proves the isolation is real.

## Risks / Trade-offs

- [Spring may make some clients follow redirects inside the request factory (for example the JDK `HttpClient` when configured to)] → the adapter then sees the final response's headers with the original request URI, because Spring does not expose the final URI. Documented in the Javadoc. De-dup keys stay per requested endpoint, which is what users call.
- [Blocking listeners on the reactive thread] → documented. Omen's own work is non-blocking.
- [Automatic Spring modules force lint exceptions] → limited to two keys in one module.
- [`compileOnly` hides the supported Spring version from the POM] → the Javadoc and README state "Spring Framework 7.x". A missing Spring at run time fails fast with `NoClassDefFoundError` on first use of the adapter, which is acceptable for a Spring-only module.
- [`MockRestServiceServer` might pull in WebFlux classes in the isolated loader] → the isolation test proves otherwise. If it does, the helper falls back to a hand-written `ClientHttpRequestExecution`, and the test still covers the adapter's own class graph.
- [`RestTemplate` is deprecated for removal since Spring Framework 7.1 (found during implementation)] → it still works and is still widely used, so the blocking adapter supports it. The adapter itself only implements `ClientHttpRequestInterceptor`, which `RestClient` keeps using, so removing `RestTemplate` later needs no adapter change. The Javadoc recommends `RestClient`.
- [Users on Spring 6.x] → not tested. `HttpHeaders.forEach(BiConsumer)` resolves to `Map.forEach` there, so it likely works, but no promise is made.

## Migration Plan

Additive: a new artifact, nothing published yet, no change to existing modules. Rollback is removing the subproject and its `include`.
