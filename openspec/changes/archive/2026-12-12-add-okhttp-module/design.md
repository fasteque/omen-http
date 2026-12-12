# Design

## Context

`omen-core` is in place (archived change `2026-11-22-add-core-module`). Adapters need only two things from it: `new ResponseInfo(method, uri, status, headers)` and `Omen.evaluate(ResponseInfo)`. `ResponseInfo` copies headers into an immutable, case-insensitive map, so adapters cannot mutate anything through it. Outside strict mode `evaluate` never throws: listener and rule failures are contained in core. In strict mode it throws `OmenStrictModeException`, a `RuntimeException` carrying `notices()`.

The build has one convention plugin, `omen.java-library` (toolchain 25, `release = 17`, `-Xlint:all -Werror`, javadoc `-Werror`, LICENSE in every jar). Versions live in `gradle/libs.versions.toml` (JUnit BOM 6.0.0, AssertJ 3.27.7). No OkHttp artifact is in the local Gradle cache, so the exact OkHttp version is picked at implementation time.

How OkHttp treats interceptor exceptions shapes the strict-mode design. For async calls, `RealCall.AsyncCall.run` passes an `IOException` to `Callback.onFailure`. Any other `Throwable` cancels the call and calls `onFailure` with a generic "canceled due to …" `IOException`, then **rethrows the original on the dispatcher thread**, which kills the thread's task and crashes Android apps through the uncaught-exception handler. Retrofit and generated clients also only map `IOException` to their failure paths.

## Goals / Non-Goals

**Goals:**
- One class to install: `client.newBuilder().addInterceptor(new OmenInterceptor(omen))`.
- Zero observable effect on the call outside strict mode, which the tests check by object identity and byte comparison, not only by "no exception".
- Strict-mode failures behave like any other OkHttp I/O failure, both sync and async.

**Non-Goals:**
- Evaluating request headers, response bodies or trailers.
- An adapter-specific configuration surface (filters by host, per-client rule sets): one `Omen` per interceptor covers that.
- A Kotlin-specific API or extension functions.
- Certifying older OkHttp lines (4.x): the adapter uses only API that exists there, but it is built and tested against 5.x only.

## Decisions

### Module and dependencies
- New subproject `omen-okhttp/` (directory = artifact name, as for core), `include("omen-okhttp")` in settings, applying `omen.java-library`.
- `api(project(":omen-core"))` and `api(libs.okhttp)`: both appear in the adapter's public signatures (`Omen`, `Interceptor`, `Notice`), so consumers need them at compile time. Alternative: `compileOnly` OkHttp, so the user's own OkHttp version always wins. Rejected: the adapter is useless without OkHttp, and a declared dependency documents the minimum version. Gradle and Maven both still let the user's newer version win.
- Catalog entries `okhttp`, `mockwebserver3` and `mockwebserver3-junit5` share one `version.ref`, the latest stable OkHttp 5.x at implementation time. No `okhttp-bom` platform in the published dependencies, so the POM lists exactly the two direct dependencies the library-build delta requires.
- Tests: JUnit BOM, Jupiter, AssertJ, `mockwebserver3` and `mockwebserver3-junit5`, all test-scoped. `verifyNoRuntimeDependencies` stays in `omen-core` only.

### JPMS
- `module ch.fasteque.omen.okhttp { requires transitive ch.fasteque.omen; requires transitive okhttp3; exports ch.fasteque.omen.okhttp; }`. `transitive` because both modules' types appear in the adapter's API, which satisfies the "Adapter module resolves" scenario.
- OkHttp's module name must be checked against the chosen jar (`jar --describe-module`); `okhttp3` is expected. If it is an automatic module, `-Xlint:all -Werror` fails on `requires-transitive-automatic` / `requires-automatic`. In that case only `omen-okhttp`'s `JavaCompile` disables those two lint keys. The convention plugin stays strict for every other module.
- Alternative: no `module-info`, just `Automatic-Module-Name`. Rejected: inconsistent with core, and modular consumers would lose `requires transitive`.

### Public API
- `public final class OmenInterceptor implements okhttp3.Interceptor` with `public OmenInterceptor(Omen omen)` (null-checked). It is immutable and thread-safe, and one instance can be shared across clients. A constructor matches OkHttp idioms (`new HttpLoggingInterceptor()`). A static factory can be added later without breaking callers if options appear.
- `public final class OmenStrictModeIOException extends IOException`: constructor takes the core `OmenStrictModeException` as cause, reuses its message, and has `List<Notice> notices()` delegating to the cause. Alternatives: `UncheckedIOException`, which is not an `IOException` and has the same async problem described in Context. Or making the core exception an `IOException`, which would force a checked exception onto `evaluate` and onto the Spring adapter, and change core. Both rejected.

### Intercept flow
```java
Response response = chain.proceed(chain.request());   // request untouched; IOExceptions propagate as-is
try {
    evaluator.accept(toResponseInfo(response));
} catch (OmenStrictModeException e) {
    response.close();
    throw new OmenStrictModeIOException(e);
} catch (RuntimeException e) {
    warnOnce(e);                                       // contained: never fail the call
}
return response;                                       // same instance
```
- Method and URI come from `response.request()`, not `chain.request()`. As an application interceptor, `chain.request()` is the original request, while `response.request()` is the final one after redirects. As a network interceptor, both are the current hop. This gives the "Position in the interceptor chain" behaviour without code that knows its position. The URI is `HttpUrl.uri()`.
- Headers: iterate `Headers` by index (`name(i)`, `value(i)`) into a `LinkedHashMap<String, List<String>>`, keeping order and repeats. `Headers.toMultimap()` is not used because it lower-cases names. Case merging is left to `ResponseInfo`.
- The body is never touched: no `peekBody`, no `body().source()`.
- `warnOnce`: an `AtomicBoolean` per interceptor plus `System.getLogger("ch.fasteque.omen")` at WARNING, the same logger name users already configure for core. Core contains its own failures, so this only catches adapter-side bugs such as an unexpected `HttpUrl.uri()` failure.
- Test seam: a package-private constructor taking a `Consumer<ResponseInfo>` evaluator. The public constructor passes `omen::evaluate`. This is how the internal-failure path gets tested without changing core.

### Strict mode and the interceptor chain
- Closing the response before throwing releases the connection. Without it, OkHttp reports a leaked connection and the pool can starve.
- As an application interceptor, the adapter runs outside `RetryAndFollowUpInterceptor`, so a strict failure is never retried. That is the documented, tested installation.
- As a network interceptor, OkHttp treats a generic `IOException` as recoverable and, if another route exists (a multi-address host or a proxy fallback), may resend the request. The Javadoc says to install as an application interceptor when using strict mode. Alternative: extend `ProtocolException`, which OkHttp does not retry. Rejected: semantically false, and code that catches `ProtocolException` would misread Omen failures.

### Testing approach
JUnit Jupiter + AssertJ + `mockwebserver3` with its JUnit 5 extension, tests in package `ch.fasteque.omen.okhttp`. Omen is built through the public builder only: notices are observed through instance listeners, and `logging(false)` keeps test output quiet. Specific techniques:
- Identity: an outer interceptor and an inner interceptor capture the responses around the adapter; assert `isSameAs`.
- Body: 1 MiB random body, compare bytes.
- Request identity: send the same `POST` through clients with and without the adapter, then compare `RecordedRequest` method, path, headers and body.
- Async: a `Dispatcher` over an `ExecutorService` whose `ThreadFactory` installs an uncaught-exception handler that records into a list. A `CompletableFuture` is completed from `onFailure` or failed from `onResponse`. After the call, shut down the executor and await termination, then assert the list is empty.
- Network failure: a mock response with the disconnect-after-request socket policy. Compare the exception class with a client without the adapter.
- Internal failure: the package-private seam with a throwing evaluator, plus a `java.util.logging.Handler` on logger `ch.fasteque.omen`, which is the default `System.Logger` backend in tests. Assert one WARNING across two calls.

## Risks / Trade-offs

- [OkHttp 5 pulls in the Kotlin standard library transitively] → inherent to OkHttp, and users of the adapter already have it. Noted in the module Javadoc.
- [OkHttp's JPMS name or automatic-module status differs from expectation] → verified in the first build task. The lint relaxation is scoped to this module.
- [Strict failures as a network interceptor may be retried on another route] → documented. Strict mode is for tests and CI, where single-address mock servers are the norm.
- [Network interceptor sees cache-miss hops only, application interceptor also sees cache hits, whose headers come from the cache] → expected OkHttp semantics. Javadoc explains which position to pick.
- [`OmenStrictModeIOException.notices()` relies on the cause's transient notice list, which is empty-or-null after Java serialization] → `notices()` returns an empty list when the cause's list is unavailable. Serializing this exception is not a supported use.
- [OkHttp 4.x users get OkHttp 5 forced through dependency resolution] → OkHttp 5 is binary compatible with 4.x for JVM consumers. Users can still pin 4.x at their own risk.

## Migration Plan

Additive: a new artifact, nothing published yet, no core change. Rollback is removing the subproject and its `include`.

## Open Questions

- Resolved in task 1.1: OkHttp 5.5.1, whose jar has a real module descriptor (`META-INF/versions/9/module-info.class`, module `okhttp3`, `requires transitive kotlin.stdlib` and `okio`), so no lint relaxation is needed.
