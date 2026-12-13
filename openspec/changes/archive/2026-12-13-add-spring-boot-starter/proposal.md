# Proposal

## Why

Using Omen in a Spring Boot application takes hand-written wiring today: building an `Omen` instance, and registering `OmenClientHttpRequestInterceptor` and `OmenExchangeFilterFunction` on every client builder. The earlier `omen-spring` proposal set the starter aside for v0.2. With 0.1.0 released, adding one dependency should be enough: Omen is configured from `application.yml` and applied to every client the application builds through Boot's builders.

## What Changes

- New Gradle subproject and published artifact `ch.fasteque.omen:omen-spring-boot-starter`, package `ch.fasteque.omen.spring.boot`. It uses the shared `omen.java-library` conventions.
- **One module, not two.** Spring Boot's guide for third-party starters suggests an `acme-spring-boot` auto-configure module plus an `acme-spring-boot-starter`. It also says the two can be one module when the auto-configuration is simple, named `acme-spring-boot-starter`. Omen's auto-configuration is one class plus one properties class, so this change ships a single module. The name keeps Boot's rule that only Spring Boot's own modules start with `spring-boot`.
- An auto-configuration, enabled by default, that:
  - creates an `Omen` bean from `omen.*` properties, and backs off when the application defines its own `Omen` bean;
  - registers Omen's adapters through Boot's customizer beans: `RestClientCustomizer` (`RestClient.Builder`), `RestTemplateCustomizer` (`RestTemplateBuilder`) and `WebClientCustomizer` (`WebClient.Builder`). Each is created only when its client stack is on the classpath, and each also applies to a user-defined `Omen` bean;
  - adds every `NoticeListener` bean to the auto-configured `Omen`, in bean order.
- `omen.enabled=false` turns all of it off: no `Omen` bean and no customizers, even when the application defines its own `Omen` bean.
- Properties under `omen`:
  - `omen.logging`;
  - `omen.strict.enabled` and `omen.strict.minimum-level`;
  - deprecation preset: `omen.deprecation.enabled`, `sunset-within`, `sunset-once`;
  - rate-limit preset: `omen.rate-limit.enabled` (off by default), `below`, `level`, `once`;
  - custom rules: `omen.rules.<id>.header` plus an ordered list of `branches`. Each branch has exactly one condition (`present`, `equals`, `matches`, `date-within`, `date-in-past`, `below`), a `level`, and `once` (true by default).
  - The deprecation preset is on by default, so the starter warns about deprecated and sunsetting APIs with no configuration at all. The rate-limit preset is off by default and is turned on with `omen.rate-limit.enabled=true`, because it warns on every response whose remaining quota is low, not once per endpoint. Invalid rule configuration fails application startup with a message that names the property.
- Configuration metadata is generated at build time by `spring-boot-configuration-processor`, so IDEs complete and document every `omen.*` key.
- Published dependencies are `omen-spring` only, which brings `omen-core`. Spring Boot and Spring Framework stay optional (`compileOnly`), so the application's own Boot 4 version decides which ones are used.
- README: an install line for the starter and a short `application.yml` example.
- The read-only guarantees of `omen-spring` carry over unchanged. The starter only builds `Omen` and registers the existing adapters; it does not intercept anything itself.

Out of scope:
- **OkHttp:** OkHttp is not auto-configured. The `Omen` bean can still be passed to `OmenInterceptor` by hand.
- **Micrometer, Actuator and Boot's HTTP service client groups:** no dedicated work. These groups may still pick up the customizers through Boot itself.
- **Other properties:** the dedup bound, a custom clock and endpoint key functions have no properties. Applications that need them define their own `Omen` bean.
- **Other modules:** no change to `omen-core`, `omen-okhttp` or `omen-spring`.
- **Spring Boot 3.x:** not supported.

## Capabilities

### New Capabilities
- `spring-boot-starter`: How Omen is set up in a Spring Boot application. It covers the switch that turns everything off, the `omen.*` properties and how they map to Omen's presets, rules, strict mode and logging, backing off for a user-defined `Omen` bean, picking up listener beans, registering adapters on Boot's client builders, and shipped configuration metadata.

### Modified Capabilities
- `library-build`: The library subprojects now include `omen-spring-boot-starter`, and the Java 17 and license requirements name it too. New requirements cover its coordinates and module name, and its published dependencies: `omen-spring` only, with Spring Boot and Spring Framework supplied by the application.

## Impact

- **Build:**
  - `settings.gradle.kts` gains `include("omen-spring-boot-starter")`.
  - `gradle/libs.versions.toml` gains Spring Boot 4.2.0 with `spring-boot-autoconfigure`, `spring-boot-restclient`, `spring-boot-webclient`, `spring-boot-configuration-processor`, `spring-boot-autoconfigure-processor` and `spring-boot-test`. Boot 4.2.0 is built on Spring Framework 7.1.0, the version `omen-spring` already uses.
- **New code:** `omen-spring-boot-starter/`, with the auto-configuration, the properties classes, the `AutoConfiguration.imports` registration and `ApplicationContextRunner` tests.
- **Public API:** new package `ch.fasteque.omen.spring.boot`, and new configuration keys under `omen`. No change to existing packages.
- **Publishing:** a fourth artifact in the Central deployment. It needs no new publishing setup because it applies the shared convention.
- **Docs:** README *Install* and a new Spring Boot section.
