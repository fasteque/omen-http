# Tasks

## 1. Module skeleton

- [x] 1.1 Add a `spring` version ref (latest stable 7.x) with catalog entries `spring-web`, `spring-webflux`, `spring-test`; verify `./gradlew help` succeeds
- [x] 1.2 Add `include("omen-spring")` and `omen-spring/build.gradle.kts` applying `omen.java-library`, with `api(project(":omen-core"))`, `compileOnly` `spring-web` and `spring-webflux`, and test-only Spring (web, webflux, test), JUnit BOM, Jupiter, AssertJ, launcher and MockWebServer; verify `./gradlew projects` lists `:omen-spring` and `./gradlew :omen-spring:dependencies --configuration runtimeClasspath` shows only `omen-core` (no `org.springframework` or `io.projectreactor`)
- [x] 1.3 Add `module-info.java` (`ch.fasteque.omen.spring`, `requires transitive ch.fasteque.omen`, `requires static` for the Spring and Reactor automatic modules actually needed, single export) and `package-info.java`, disabling only `requires-automatic` and `exports` in this module's `JavaCompile`; verify (once the first adapter class exists) that `./gradlew :omen-spring:build` passes with `-Werror`, `javap -v` shows major version 61, `jar --describe-module` shows the module name, `requires transitive ch.fasteque.omen`, the static requires and the single export, and the jar contains `META-INF/LICENSE`

## 2. Blocking adapter (RestTemplate, RestClient)

- [x] 2.1 Implement `SpringResponses.headers(HttpHeaders)` and `OmenClientHttpRequestInterceptor` (public `Omen` constructor, package-private seam): execute unchanged, build `ResponseInfo` from request method/URI, status and headers, evaluate, return the same response; verify `MockRestServiceServer` tests for "RestTemplate notice", "RestClient notice", "Error status evaluated, client behaviour kept", and the blocking cases of "Repeated header" and "Value with commas kept whole"
- [x] 2.2 Add blocking pass-through tests; verify "Same blocking response instance", "Body still readable" (1 MiB, byte comparison) and "Blocking request identical" (expectations on method, URI, headers and exact body, run with and without the adapter)
- [x] 2.3 Contain `IOException`/`RuntimeException` during evaluation with a once-per-instance WARNING on `ch.fasteque.omen`; verify blocking tests for "Throwing listener", "Internal failure contained" (seam + JUL handler, one WARNING across two calls) and "I/O failure propagates as-is" (`withException`, same exception type as without the adapter)
- [x] 2.4 On `OmenStrictModeException`, close the response and rethrow it unchanged; verify "RestTemplate fails with Omen's exception" (including a recorded `close()`), "RestClient fails with Omen's exception" (not a `RestClientException`) and the blocking "Below minimum level passes"

## 3. Reactive adapter (WebClient)

- [x] 3.1 Implement `OmenExchangeFilterFunction` (public `Omen` constructor, package-private seam) evaluating inside `flatMap` and returning the same `ClientResponse`; verify `WebClient` + `JdkClientHttpConnector` + MockWebServer tests for "WebClient notice", "Each subscription is one exchange", and the reactive cases of "Repeated header" and "Value with commas kept whole"
- [x] 3.2 Add reactive pass-through tests; verify "Same reactive response instance", "Body still readable" (1 MiB) and "Reactive request identical" (`RecordedRequest` comparison with and without the adapter)
- [x] 3.3 Contain `RuntimeException`s with the same once-per-instance WARNING; verify reactive tests for "Throwing listener", "Internal failure contained" and "I/O failure propagates as-is" (close-socket effect, same exception type as without the adapter)
- [x] 3.4 On `OmenStrictModeException`, release the body and return `Mono.error` with the unchanged exception; verify "WebClient call errors" (exception type, notice, no value emitted, `releaseBody()` recorded via `ClientResponseWrapper`), "Client usable after failure" and the reactive "Below minimum level passes"

## 4. Stack independence

- [x] 4.1 Add the isolated-class-loader test (runtime classpath minus `spring-webflux` and `reactor-core`, platform parent) running an `IsolatedRestTemplateCheck` helper through the blocking adapter; verify "RestTemplate without WebFlux" returns one notice, and that loading `OmenExchangeFilterFunction` in the same loader fails (isolation sanity check)

## 5. Documentation

- [x] 5.1 Write Javadoc for both adapters and the package: registration snippets for `RestTemplate`, `RestClient` and `WebClient`, read-only guarantee, strict mode (Omen's exception unchanged, not a `RestClientException`; `Mono.error` for `WebClient`), optional dependencies and "Spring Framework 7.x", redirect/URI caveat, no blocking listeners with `WebClient`; verify `./gradlew :omen-spring:javadoc` passes with `-Werror`

## 6. Integration check

- [x] 6.1 Run `./gradlew clean build --no-build-cache` from the repository root; verify all three modules build, all tests pass, and `omen-core`'s `verifyNoRuntimeDependencies` still passes
- [x] 6.2 Run `openspec validate add-spring-module --strict`; verify it reports no errors or warnings

## Workflow follow-up

- On archive, update the `library-build` main spec's Purpose to name `omen-spring` among the published artifacts (a delta cannot change Purpose).
