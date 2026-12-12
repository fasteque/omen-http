# Tasks

## 1. Module skeleton

- [x] 1.1 Add catalog entries `okhttp`, `mockwebserver3`, `mockwebserver3-junit5` sharing one `okhttp` version ref (latest stable OkHttp 5.x); check the OkHttp jar's module name with `jar --describe-module` and note it in design.md if it is not `okhttp3`; verify `./gradlew help` succeeds
- [x] 1.2 Add `include("omen-okhttp")` and `omen-okhttp/build.gradle.kts` applying `omen.java-library`, with `api(project(":omen-core"))`, `api(libs.okhttp)` and test-only JUnit BOM, Jupiter, AssertJ, launcher and MockWebServer; verify `./gradlew projects` lists `:omen-okhttp` and `./gradlew :omen-okhttp:dependencies --configuration runtimeClasspath` shows exactly `omen-core` and `okhttp` as direct dependencies
- [x] 1.3 Add `module-info.java` (`ch.fasteque.omen.okhttp`, `requires transitive ch.fasteque.omen`, `requires transitive okhttp3`, `exports ch.fasteque.omen.okhttp`) and `package-info.java`; if OkHttp is an automatic module, disable only `requires-automatic` / `requires-transitive-automatic` in this module's `JavaCompile`; verify `./gradlew :omen-okhttp:build` passes with `-Werror`, `javap -v` on a class shows major version 61, `jar --describe-module` shows the module name, both `requires transitive` and the single export, and the jar contains `META-INF/LICENSE`

## 2. Read-only interceptor

- [x] 2.1 Implement `OmenInterceptor` (public `OmenInterceptor(Omen)`, package-private `Consumer<ResponseInfo>` seam): proceed with the unchanged request, build `ResponseInfo` from `response.request()` method and `url().uri()`, `code()` and index-iterated headers, evaluate, return the same response; verify MockWebServer tests for "Matching header produces a notice", "Non-2xx responses are evaluated", "No matching header", "Repeated header" and "Value with commas kept whole"
- [x] 2.2 Add pass-through tests; verify tests for "Same response instance" (outer/inner capturing interceptors, `isSameAs`), "Body still readable" (1 MiB random body, byte comparison) and "Server sees an identical request" (POST with headers and body, compared through `RecordedRequest`)
- [x] 2.3 Contain adapter-side `RuntimeException`s with a once-per-instance WARNING on `System.getLogger("ch.fasteque.omen")`; verify tests for "Throwing listener", an internal failure through the seam (JUL handler records exactly one WARNING across two calls, both calls succeed), and "Network failure propagates as-is" (disconnect-after-request, same exception class as a client without the adapter)
- [x] 2.4 Add redirect tests for both installation positions; verify "Redirect as application interceptor" (one notice, `/new`, 200) and "Redirect as network interceptor" (two notices, `/old` 301 then `/new` 200)

## 3. Strict mode

- [x] 3.1 Implement `OmenStrictModeIOException extends IOException` (cause = `OmenStrictModeException`, same message, `notices()` delegating to the cause and falling back to an empty list) and in the interceptor close the response and throw it on `OmenStrictModeException`; verify tests for "Synchronous call fails" (exception type, notices, cause) and "Below minimum level passes"
- [x] 3.2 Add the async strict test with a `Dispatcher` over an executor whose threads record uncaught exceptions; verify "Enqueued call fails": `onFailure` gets `OmenStrictModeIOException` with the notice, `onResponse` is not called, and after the executor terminates no uncaught exception was recorded
- [x] 3.3 Add resource and retry tests; verify "Client usable after failure" (next call on the same client succeeds) and "No retry" (`server.requestCount` increases by exactly one for a failing call, with retry on connection failure left at its default)

## 4. Documentation

- [x] 4.1 Write Javadoc for `OmenInterceptor`, `OmenStrictModeIOException` and the package: installation snippet, application vs network position (redirects, cache hits, strict mode should use the application position), read-only guarantee, strict-mode failure surface for sync/async/Retrofit, Kotlin stdlib pulled in by OkHttp; verify `./gradlew :omen-okhttp:javadoc` passes with `-Werror`

## 5. Integration check

- [x] 5.1 Run `./gradlew clean build` from the repository root; verify both modules build, all tests pass, and `omen-core`'s `verifyNoRuntimeDependencies` still passes
- [x] 5.2 Run `openspec validate add-okhttp-module --strict`; verify it reports no errors or warnings

## Workflow follow-up

- Archive the change after review, then start the `omen-spring` adapter change.
