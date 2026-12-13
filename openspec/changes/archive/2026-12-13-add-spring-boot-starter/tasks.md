# Tasks

## 1. Module skeleton

- [x] 1.1 Add a `spring-boot = "4.2.0"` version ref with catalog entries `spring-boot-autoconfigure`, `spring-boot-restclient`, `spring-boot-webclient`, `spring-boot-configuration-processor`, `spring-boot-autoconfigure-processor`, `spring-boot-test` and `spring-boot-configuration-metadata`; verify `./gradlew help` succeeds and `spring-boot-4.2.0.pom` still lists `spring-core` 7.1.0, the catalog's `spring` version
- [x] 1.2 Add `include("omen-spring-boot-starter")` and `omen-spring-boot-starter/build.gradle.kts` applying `omen.java-library`. Dependencies:
  - `api(project(":omen-spring"))`;
  - `compileOnly`: `spring-boot-autoconfigure`, `spring-boot-restclient`, `spring-boot-webclient`, `spring-web`, `spring-webflux`;
  - `annotationProcessor`: both Boot processors;
  - test: `spring-boot-test`, `spring-boot-restclient`, `spring-boot-webclient`, `spring-boot-configuration-metadata`, `spring-web`, `spring-webflux`, JUnit BOM, Jupiter, AssertJ, launcher, `mockwebserver3`.

  Verify `./gradlew projects` lists `:omen-spring-boot-starter`.
- [x] 1.3 Add a `verifyRuntimeDependencies` check, modelled on `omen-core`'s `verifyNoRuntimeDependencies` and wired into `check`, that fails when `runtimeClasspath` resolves any module other than `omen-spring` and `omen-core`. Set `Automatic-Module-Name: ch.fasteque.omen.spring.boot` in the jar manifest, and add `package-info.java`. Verify:
  - `./gradlew :omen-spring-boot-starter:check` runs the new task;
  - temporarily adding a `runtimeOnly` Spring dependency makes the task fail;
  - `unzip -p` of the built jar's `META-INF/MANIFEST.MF` shows the module name;
  - the jar contains `META-INF/LICENSE`;
  - `javap -v` on a compiled class shows major version 61.

## 2. Properties and Omen bean

- [x] 2.1 Implement `OmenProperties` (JavaBeans, nested `Strict`, `Deprecation`, `RateLimit`, `Rule`, `Branch`, with the defaults from design.md and field Javadoc) and `OmenAutoConfiguration`:
  - `@AutoConfiguration`, `@ConditionalOnBooleanProperty("omen.enabled", matchIfMissing = true)`, `@EnableConfigurationProperties`;
  - `@ConditionalOnMissingBean` `Omen` bean built by the package-private `OmenFactory`;
  - registered in `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.

  If the build fails on `-Xlint:processing` or on missing accessor Javadoc, apply only the module-local fallback in design.md. Verify `ApplicationContextRunner` tests for "Zero configuration", "Rate-limit preset off by default", "Disabled" (no `Omen` bean) and "Backing off".
- [x] 2.2 Map presets, strict mode and logging in `OmenFactory`. Verify, by evaluating `ResponseInfo`s against the context's `Omen` bean:
  - "Deprecation preset off";
  - "Sunset window" (90d, sunset 60 days ahead → ERROR);
  - "Rate-limit preset opt-in";
  - "Rate-limit threshold and level";
  - "Rate-limit once";
  - "Minimum level" and strict mode on (the bean throws `OmenStrictModeException`);
  - "Logging off": a JUL handler on `ch.fasteque.omen` records nothing, and a listener bean still receives the notice.
- [x] 2.3 Map custom rules: the six conditions, `level`, `once`/`always`, branch order, and the map key as rule id. Verify tests for "Escalating branches", "Every condition is available" (each property rule against its Java-DSL twin on the same responses), "Always instead of once" and "Rules alongside presets".
- [x] 2.4 Make `OmenProperties` implement Spring's `Validator`, with the checks listed in design.md and errors on field paths. Verify that `context.getStartupFailure()` messages name the property for:
  - "Two conditions in one branch";
  - "Missing header";
  - "Id clash with a preset";
  - a branch with no condition;
  - a missing `level`;
  - an invalid `matches` regex;
  - a rule with no branches.
- [x] 2.5 Add `NoticeListener` beans to the auto-configured `Omen` in `orderedStream()` order, but not to a user-defined `Omen`. Verify "Two listener beans" (`@Order` 1 and 2, recorded call order), "No listener beans", and that a listener bean next to a user-defined `Omen` receives nothing from it.

## 3. Client builder customizers

- [x] 3.1 Add the `RestClientCustomizer` nested configuration (`@ConditionalOnClass`, `ObjectProvider<Omen>.ifUnique`, a new `OmenClientHttpRequestInterceptor` per builder). Verify, with a runner that adds `RestClientAutoConfiguration` and calls `MockWebServer`:
  - "RestClient" (exactly one notice);
  - "User instance applied to clients";
  - "Disabled with a user Omen bean";
  - "Clients built by hand are untouched";
  - "Strict mode fails the call";
  - "Response body and status kept" (404 with body, same exception type and body as a runner without `OmenAutoConfiguration`);
  - two clients built from one builder each produce one notice per response.

  Add any Boot test-only module the runner needs.
- [x] 3.2 Add the `RestTemplateCustomizer` nested configuration (`getInterceptors().add(...)`). Verify "RestTemplate" with a `RestTemplate` from the context's `RestTemplateBuilder` (exactly one notice).
- [x] 3.3 Add the `WebClientCustomizer` nested configuration (`builder.filter(...)`). Verify "WebClient" with a `WebClient` from the context's `WebClient.Builder` over `JdkClientHttpConnector` (exactly one notice).
- [x] 3.4 Verify the classpath scenarios with `FilteredClassLoader`:
  - "Blocking clients only": WebFlux, Reactor and Boot's `webclient` package hidden; context starts; `RestClient` carries Omen; no `WebClientCustomizer` bean;
  - "Reactive client only": Boot's `restclient` package hidden; context starts; `WebClient` carries Omen;
  - "No client stack": both hidden; context starts with the `Omen` bean.

## 4. Configuration metadata

- [x] 4.1 Check the generated `META-INF/spring-configuration-metadata.json`, adding `additional-spring-configuration-metadata.json` only if a key lacks a description or default. Verify a test using `ConfigurationMetadataRepositoryJsonBuilder` for "Metadata present" (every listed key has a description, and `strict.minimum-level` and `rate-limit.level` list the level values) and "Defaults documented" (`omen.rate-limit.below` = 10, `omen.rate-limit.enabled` = false, `omen.deprecation.enabled` = true). Also verify the file is inside the built jar.

## 5. Documentation and integration

- [x] 5.1 README:
  - add the starter to *Install*;
  - add a *Spring Boot* section after *Quick start*: a short `application.yml` (deprecation `sunset-within` tuned, the rate-limit preset opted in with `enabled: true` and a comment that it is off by default, strict off, one custom rule with two branches), plus notes that listener beans are picked up, that a user-defined or `@Primary` `Omen` bean takes over, that OkHttp still needs `new OmenInterceptor(omen)`, and that the starter replaces manual adapter registration on Boot builders;
  - state "Spring Boot 4" in *Requirements*.

  Verify that every key in the example binds without error, with a test that loads the README's YAML into an `ApplicationContextRunner`.
- [x] 5.2 Run `./gradlew build` and the CI matrix locally (`-Pomen.testJavaVersion=17` and `21`). Verify:
  - `publishToMavenLocal -Pversion=0.2.0-SNAPSHOT` produces the starter's jar, sources, javadoc, `.pom` and `.module`;
  - the POM lists only `omen-spring` as a dependency, and has the shared name, description, license, developer and SCM metadata;
  - the other three modules' outputs are unchanged.

## Workflow follow-up

- Review the change, then archive it with the OpenSpec archive workflow so `spring-boot-starter` becomes a main spec and the `library-build` delta is merged.
- Release as 0.2.0 following `RELEASING.md` once the change is archived.
