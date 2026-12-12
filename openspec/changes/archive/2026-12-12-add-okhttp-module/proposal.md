# Proposal

## Why

`omen-core` can evaluate a response, but nothing feeds it real HTTP traffic yet. OkHttp is the first adapter in the brief because one `Interceptor` also covers Retrofit and most OpenAPI-generated Java/Kotlin clients, so it reaches the most SDKs for the least code. Without it, every user would still hand-write the interceptor Omen exists to replace.

## What Changes

- New Gradle subproject and published artifact `ch.fasteque.omen:omen-okhttp` (package and JPMS module `ch.fasteque.omen.okhttp`), applying the shared `omen.java-library` conventions and depending on `omen-core` and OkHttp.
- New public class `OmenInterceptor` (an `okhttp3.Interceptor`) that, for every response, builds a `ResponseInfo` (request method and URL, status code, all response headers) and calls `Omen.evaluate`.
- Outside strict mode the interceptor is read-only: it returns the exact response it received, never reads or buffers the body, never touches the request, never throws, and never changes whether the call succeeds.
- In strict mode, a core `OmenStrictModeException` is rethrown as a new `OmenStrictModeIOException` (an `IOException` subclass that carries the notices). OkHttp handles it like any I/O failure: `Call.execute()` throws it, and async calls get it in `Callback.onFailure` without an uncaught exception on the dispatcher thread. The response is closed before throwing so no connection leaks.
- Tests use OkHttp `MockWebServer` (JUnit 5), for both synchronous and asynchronous calls.
- Build conventions now cover more than one published module: the "exactly one library subproject" wording is replaced, and the Java 17, coordinates/module-name and license guarantees apply to every published module. The zero-runtime-dependency rule stays specific to `omen-core`.

Out of scope: the Spring adapter (`omen-spring`, a separate change), Micrometer, Spring Boot starter, Ktor, Maven Central publishing, and any change to `omen-core` behaviour or API.

## Capabilities

### New Capabilities
- `okhttp-adapter`: How Omen plugs into OkHttp: which data from a call reaches `Omen.evaluate`, the read-only guarantee outside strict mode, and how strict-mode failures surface for synchronous and asynchronous calls.

### Modified Capabilities
- `library-build`: The build holds several library subprojects instead of exactly one; Java 17 compatibility, coordinates/JPMS naming and the Apache 2.0 license apply to every published module (`omen-okhttp` included), while zero runtime dependencies remains a rule for `omen-core` only.

## Impact

- Build: `settings.gradle.kts` gains `include("omen-okhttp")`; `gradle/libs.versions.toml` gains OkHttp and MockWebServer (`mockwebserver3`, `mockwebserver3-junit5`) entries.
- New code: `omen-okhttp/` with `OmenInterceptor`, `OmenStrictModeIOException`, `module-info.java`, `package-info.java`, and tests.
- Dependencies: `omen-okhttp` exposes `omen-core` and OkHttp (and, through OkHttp, the Kotlin standard library) to consumers. `omen-core` is unchanged and keeps zero runtime dependencies.
- Public API: new package `ch.fasteque.omen.okhttp`. No change to `ch.fasteque.omen`.
