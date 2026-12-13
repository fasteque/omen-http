# Design

## Context

`omen-spring` provides `OmenClientHttpRequestInterceptor` (for `RestTemplate` and `RestClient`) and `OmenExchangeFilterFunction` (for `WebClient`). Both are immutable, take an `Omen` in their constructor, and can be shared. Every Spring and Reactor dependency is `compileOnly`, and the module is a named JPMS module with `requires static` on Spring. The starter must not change how the adapters behave; see `specs/spring-boot-starter`.

Facts checked against Spring Boot 4.2.0, the latest release, which is built on Spring Framework 7.1.0, the version in `gradle/libs.versions.toml`:
- **Split modules.** Boot 4 split the client support into separate modules.
  - `spring-boot-restclient` contains `org.springframework.boot.restclient.RestClientCustomizer`, `RestTemplateCustomizer`, `RestTemplateBuilder`, and `RestClientAutoConfiguration` and `RestTemplateAutoConfiguration` in `...restclient.autoconfigure`.
  - `spring-boot-webclient` contains `org.springframework.boot.webclient.WebClientCustomizer` and `WebClientAutoConfiguration`, and depends on `spring-webflux`.
  - Both depend on `spring-boot` and `spring-boot-http-client`.
- **Who applies customizers.** Boot's builder auto-configurations apply every customizer bean to each builder they hand out. The HTTP service client group configurers (`RestClientCustomizerHttpServiceGroupConfigurer`, `WebClientCustomizerHttpServiceGroupConfigurer`) do the same. The starter therefore only contributes customizer beans and never touches a builder itself.
- **Starter guidance.** The guide "Creating your own starter" (Boot 4.2 reference) says:
  - modules other than Spring Boot's own must not start with `spring-boot`;
  - a simple auto-configuration may share one module with the starter, named `acme-spring-boot-starter`;
  - auto-configurations are listed in `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` and annotated `@AutoConfiguration`;
  - library dependencies should be optional;
  - keys belong in a namespace the library owns;
  - tests should use `ApplicationContextRunner` and `FilteredClassLoader`.

## Goals / Non-Goals

**Goals:**
- Two classes of behaviour: building `Omen` from properties, and contributing customizers. The mapping from properties to `Omen` is plain code that can be tested without a Spring context.
- Startup errors come out as Boot's usual "Binding to target ... failed / Property: ... / Reason: ..." report, not a stack trace from deep inside the builder.
- Builds with the project's strict settings (`-Xlint:all -Werror`, `Xdoclint:all`) and as few module-local exceptions as possible.

**Non-Goals:**
- A separate `omen-spring-boot` auto-configure module, a test starter, or a BOM.
- An `OmenBuilderCustomizer` hook for adjusting the auto-configured builder. Applications that need options without a property define their own `Omen` bean. This hook can be added later without breaking anything.
- Ordering the Omen interceptor relative to other interceptors. The adapters are read-only, so their position does not change what they see except under strict mode, and Boot's own observation customizers do not depend on it.

## Decisions

### One module, named `omen-spring-boot-starter`
- One Gradle subproject that holds the auto-configuration, the properties and the `AutoConfiguration.imports` file. It applies `omen.java-library`, so publishing, signing and POM metadata come from the convention with no new setup.
- **Alternative: `omen-spring-boot` (auto-configure) plus `omen-spring-boot-starter` (dependencies only).** Boot recommends that split when users may want the auto-configuration without the starter's opinionated dependencies. This starter's only dependency is `omen-spring`, which the auto-configuration needs anyway, so there would be nothing to leave out. Rejected, because it adds an artifact that changes nothing for users. If a later version adds optional features (Micrometer, Actuator), the split can still be made by moving code into a new `omen-spring-boot` module that the starter depends on, with no change to user coordinates.

### Dependencies
- `api(project(":omen-spring"))` is the only published dependency, and brings `omen-core`.
- `compileOnly` dependencies:
  - `spring-boot-autoconfigure`;
  - `spring-boot-restclient` and `spring-boot-webclient`;
  - `spring-web` and `spring-webflux`. These are listed explicitly because `omen-spring` keeps them `compileOnly` and Boot's modules bring them in only transitively.
- `annotationProcessor` entries:
  - `spring-boot-configuration-processor` generates `META-INF/spring-configuration-metadata.json` from `OmenProperties`.
  - `spring-boot-autoconfigure-processor` generates `META-INF/spring-autoconfigure-metadata.properties`, so Boot evaluates `@ConditionalOnClass` without loading the class.
- **Alternative: depend on `spring-boot-starter`.** That is the usual pattern for Boot's own starters. Rejected because it would put a Boot version into the user's dependency graph. Gradle resolves to the highest version, which could silently upgrade a Boot 4.0 or 4.1 application. Every application using the starter already has Boot on its classpath. This matches the `omen-spring` decision and Boot's advice to keep library dependencies optional.
- Gradle's `compileOnly` leaves the artifacts out of the POM, which consumers experience the same way as Maven `<optional>true</optional>`. A `verifyRuntimeDependencies` check, like `omen-core`'s, fails the build if `runtimeClasspath` resolves any external module other than `omen-spring` and `omen-core`.
- The catalog gets `spring-boot = "4.2.0"`, used for the Boot artifacts above and, for tests, `spring-boot-test` and `spring-boot-configuration-metadata`. The test dependencies are `spring-boot-test`, `spring-boot-restclient`, `spring-boot-webclient`, `spring-boot-configuration-metadata`, `spring-web`, `spring-webflux`, `mockwebserver3`, JUnit and AssertJ. Each additional Boot module that the client auto-configurations need at test time (for example `spring-boot-http-converter` or `spring-boot-http-codec`) is added as a test dependency once the first context test shows it is missing.

### No `module-info`; `Automatic-Module-Name` instead
- The jar manifest declares `Automatic-Module-Name: ch.fasteque.omen.spring.boot`, set in the module's build file.
- **Alternative: a named module, like the other three.** Rejected. Boot creates `@AutoConfiguration` classes and binds `@ConfigurationProperties` reflectively, so a named module would need to `opens` its package to `spring.core`, `spring.beans` and `spring.context`. Every Boot jar is an automatic module, so the module would also need `requires static` on four or more automatic modules and more lint exceptions than `omen-spring`. Spring Boot applications run on the class path, and Boot itself ships no `module-info`. The stable name keeps the option open: a later `module-info` can use the same name without breaking modular users.

### Public types in `ch.fasteque.omen.spring.boot`
- `OmenAutoConfiguration` is public, so applications can reference it in `@ImportAutoConfiguration` and `spring.autoconfigure.exclude`. It is annotated `@AutoConfiguration` and `@ConditionalOnBooleanProperty(name = "omen.enabled", matchIfMissing = true)`, which has been available since Boot 3.5, and `@EnableConfigurationProperties(OmenProperties.class)`. It is the only entry in `AutoConfiguration.imports`.
- `OmenProperties` is a public JavaBean with nested public static classes `Strict`, `Deprecation`, `RateLimit`, `Rule` and `Branch`.
  - **Why JavaBeans:** field initializers give the configuration processor the default values, and Javadoc comments on the fields give it the descriptions.
  - **Alternative: constructor binding with records.** Defaults would need `@DefaultValue` strings repeated next to Omen's own constants. Rejected.
  - `enabled` is part of the class, so `omen.enabled` gets metadata like every other key, even though only the condition reads it.
- Defaults, taken from the core constants where one exists:

  | Property | Default |
  |---|---|
  | `logging` | `true` |
  | `strict.enabled` | `false` |
  | `strict.minimum-level` | `WARN` |
  | `deprecation.enabled` | `true` |
  | `deprecation.sunset-within` | `DeprecationPreset.DEFAULT_SUNSET_WINDOW` (30 days) |
  | `deprecation.sunset-once` | `true` |
  | `rate-limit.enabled` | `false` |
  | `rate-limit.below` | `RateLimitPreset.DEFAULT_THRESHOLD` (10) |
  | `rate-limit.level` | `WARN` |
  | `rate-limit.once` | `false` |
  | `branch.once` | `true` |

- **Branch shape.** A branch is one class with nullable fields: `present` (Boolean), `equals` (String), `matches` (String), `dateWithin` (Duration), `dateInPast` (Boolean), `below` (Long), plus `level` (`Level`) and `once` (boolean).
  - A Boolean condition counts as set only when it is `true`, so `present: false` means "not set" rather than being an error.
  - **Alternative: a `condition` enum plus a `value` string.** Rejected. It loses typed binding (Boot already converts `7d` to `Duration` and rejects `below: abc`), and the YAML reads less like the Java DSL.
- **Rule map.** Rules are a `Map<String, Rule>`. Boot binds it into a `LinkedHashMap`, so YAML order is kept, which only affects the order of notices. A map key that contains a dot must be written in brackets (`omen.rules[my.rule]`), as everywhere in Boot. The README example uses plain keys.

### Building `Omen`: a package-private mapper
- `OmenFactory.create(OmenProperties, Stream<NoticeListener>)` is package-private. It applies:
  - the presets: `Presets.deprecation().sunsetWithin(...)`, plus `sunsetAlways()` when `sunset-once` is false; and `Presets.rateLimit().below(...).level(...)`, plus `once()` or `always()`;
  - each rule: `Rule.header(header).id(key)`, then for each branch the one condition, `log(level)`, then `once()` or `always()`;
  - `logging(...)`, `strict(minimumLevel)` when strict mode is enabled, and `listener(...)` for each listener in order.
- The `Omen` bean is `@Bean @ConditionalOnMissingBean Omen omen(OmenProperties, ObjectProvider<NoticeListener> listeners)`, and passes `listeners.orderedStream()`. That stream respects `@Order` and `Ordered`, which gives the order the spec requires.

### Validation: `OmenProperties` implements Spring's `Validator`
- Boot validates a `@ConfigurationProperties` object that implements `org.springframework.validation.Validator` itself, with no `@Validated` and no Jakarta Validation dependency.
- Errors are registered per field path (`rules[flag].branches[0]`, `rules[flag].header`), and Boot's `BindValidationException` failure analyzer reports them as `omen.rules.flag.branches[0]`, which is what the spec requires.
- Checks:
  - a missing `header`;
  - empty `branches`;
  - zero or more than one condition in a branch;
  - a missing `level`;
  - a `matches` value that is not a valid `Pattern`;
  - a negative `date-within` or `sunset-within`;
  - a rule key equal to `deprecation` or `rate-limit` while that preset is enabled.
- `OmenFactory` only receives valid input. If core still rejects something, for example a blank header, its `IllegalArgumentException` makes bean creation fail, which still stops startup.
- **Alternative: Jakarta Bean Validation annotations.** Rejected. They would add a runtime dependency on a validator implementation, and they cannot express "exactly one of these six fields".

### Customizers: nested configurations that resolve `Omen` lazily
```java
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass({RestClient.class, RestClientCustomizer.class})
static class RestClientConfiguration {
    @Bean
    RestClientCustomizer omenRestClientCustomizer(ObjectProvider<Omen> omen) {
        return builder -> omen.ifUnique(o -> builder.requestInterceptor(new OmenClientHttpRequestInterceptor(o)));
    }
}
```
- There are three of these: `RestClientCustomizer`, `RestTemplateCustomizer` (`restTemplate.getInterceptors().add(...)`) and `WebClientCustomizer` (`builder.filter(...)`). Each is guarded by `@ConditionalOnClass` on the client class and Boot's customizer type.
- Nested classes load only when their condition holds, so a blocking-only application never loads `WebClientCustomizer`.
- **Why `ObjectProvider.ifUnique` instead of `@ConditionalOnSingleCandidate(Omen.class)`:** Spring processes member configuration classes before the outer class's `@Bean` methods. A single-candidate condition on a nested class would not see the starter's own `Omen` bean and would skip the customizers. Resolving at customize time has no ordering problem. It also covers an application-defined bean, and with several `Omen` beans it uses the `@Primary` one, or does nothing.
  - **Alternative: a second `@AutoConfiguration(after = OmenAutoConfiguration.class)` for the customizers.** That also works, but adds a second class and a second imports entry for no behavioural gain.
- **Adapter instances.** A new adapter instance is made per built client. The adapters' "log an internal failure once" state then belongs to each client, as it does when a user registers them by hand.
- **Exactly once per built client.** Boot applies each customizer once per builder it hands out. A test builds two clients from one builder and checks that each produces one notice per response, which covers a builder being reused.

### Tests (`ApplicationContextRunner`)
- **Property mapping and validation:** a runner with `OmenAutoConfiguration` only.
  - Scenarios are checked by calling `context.getBean(Omen.class).evaluate(new ResponseInfo(...))`. That exercises the spec's notice behaviour without HTTP.
  - Startup failures are checked through `context.getStartupFailure()`, by message.
- **Builders:** a runner with `OmenAutoConfiguration` plus `RestClientAutoConfiguration`, `RestTemplateAutoConfiguration` and `WebClientAutoConfiguration`.
  - Clients are built from the context's builders and call `MockWebServer`.
  - Notices are checked through a `NoticeListener` bean.
  - `WebClient` uses `JdkClientHttpConnector`, configured explicitly if Boot's connector auto-configuration is not in the runner, so no Reactor Netty is needed.
- **Missing client stacks:** `FilteredClassLoader` hides `org.springframework.web.reactive`, `reactor` and `org.springframework.boot.webclient` (blocking only), and in a second test the `org.springframework.boot.restclient` packages (reactive only).
- **Metadata:** a test loads `META-INF/spring-configuration-metadata.json` from the compiled classes with `ConfigurationMetadataRepositoryJsonBuilder` and asserts the listed keys, their descriptions and the defaults of `rate-limit.below` (10), `rate-limit.enabled` (false) and `deprecation.enabled` (true).
- **Read-only guarantee:** not re-tested in depth; `omen-spring`'s tests already own it. One scenario checks a 404 with a body through an auto-configured `RestClient`, which shows that the starter adds no wrapping of its own.

### README
- *Install* gains `omen-spring-boot-starter` as the Spring Boot option.
- A new *Spring Boot* section after *Quick start* has a short `application.yml` with:
  - `strict` off;
  - the deprecation `sunset-within`;
  - the rate-limit preset switched on (`enabled: true`, `below`, `once: true`), commented as opt-in;
  - one custom rule with two branches.
- The section ends with three sentences:
  - `NoticeListener` beans are picked up;
  - a user-defined `Omen` bean replaces the configured one;
  - OkHttp clients still need `new OmenInterceptor(omen)`.

## Risks / Trade-offs

- [Risk] `-Xlint:all -Werror` fails on annotation-processor warnings (`-Xlint:processing`, "No processor claimed any of these annotations") because the Boot processors do not claim every annotation. → If it happens, this module's `JavaCompile` disables only `-Xlint:-processing`, the way `omen-spring` disables two keys. The convention plugin stays strict.
- [Risk] `Xdoclint:all` with `Werror` requires Javadoc on every public getter and setter of the properties classes. → Accepted. Short Javadoc on each accessor, and the field comments feed the metadata. Turning off doclint's `missing` group for this module is the fallback only if the noise hides real problems.
- [Risk] The builder auto-configurations need more Boot modules at test time than expected, for example HTTP message converters or codecs. → They are test-only dependencies, added as the first context test requires them. They are never published.
- [Risk] The starter is compiled against Boot 4.2. An application on Boot 4.0 or 4.1 could hit an API the starter uses that does not exist there. → The starter uses only the customizer interfaces, `@AutoConfiguration`, `@ConditionalOnClass`, `@ConditionalOnMissingBean`, `@ConditionalOnBooleanProperty` and `@ConfigurationProperties`, all present since Boot 4.0. The README states "Spring Boot 4", and only 4.2 is tested. Running the tests against 4.0 in CI is a possible later step.
- [Trade-off] The rate-limit preset is off by default (user decision), although the Java quick start uses it. It warns on every response below the threshold rather than once per endpoint, which is too noisy to turn on implicitly for every client in an application. → The deprecation preset alone makes the starter useful with zero configuration. Rate limits are one property away (`omen.rate-limit.enabled=true`), and the README example shows it with `once: true` as the quieter option.
- [Trade-off] With several `Omen` beans and none marked `@Primary`, the clients silently get no Omen. → This is the standard Boot behaviour for ambiguous candidates. The README tells users to define one bean or mark one `@Primary`.

## Migration Plan

Additive only: a new artifact and new keys. Existing users of `omen-spring` are unaffected. An application that already registers the adapters on Boot builders by hand and then adds the starter would evaluate each response twice and see duplicate notices. The README notes that the starter replaces that manual wiring. Releasing follows `RELEASING.md` unchanged. The new module joins the same Central deployment.
