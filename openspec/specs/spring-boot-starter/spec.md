# spring-boot-starter Specification

## Purpose

Makes Omen work in a Spring Boot application by adding one dependency. Omen is configured from `omen.*` properties and applied to every HTTP client the application builds through Boot's client builders.

## Requirements

### Requirement: Omen instance by default
When the starter is on the classpath and the application defines no `Omen` bean, the application context SHALL contain exactly one `Omen` bean built from the `omen.*` properties. With no `omen.*` property set, that instance SHALL use the deprecation preset with its default settings and no rate-limit preset, with logging on and strict mode off.

#### Scenario: Zero configuration
- **GIVEN** an application with the starter and no `omen.*` properties
- **WHEN** the context starts
- **THEN** it contains one `Omen` bean, and a response with `Deprecation: @1688169599` produces a WARN notice from rule `deprecation`

#### Scenario: Rate-limit preset off by default
- **GIVEN** the same application
- **WHEN** a response carries `RateLimit-Remaining: 3`
- **THEN** the `Omen` bean produces no notice

### Requirement: Global switch
Setting `omen.enabled=false` SHALL turn the starter off completely. It SHALL then create no `Omen` bean and register Omen on no client builder, even when the application defines its own `Omen` bean. An absent property SHALL mean enabled.

#### Scenario: Disabled
- **GIVEN** `omen.enabled=false`
- **WHEN** the context starts
- **THEN** it contains no `Omen` bean, and a `RestClient` built from the context's `RestClient.Builder` carries no Omen interceptor

#### Scenario: Disabled with a user Omen bean
- **GIVEN** `omen.enabled=false` and an application-defined `Omen` bean
- **WHEN** a `RestClient` is built from the context's `RestClient.Builder` and calls an endpoint that returns `X-Api-Warn: retiring`
- **THEN** the user's `Omen` instance evaluates nothing

### Requirement: User-defined Omen bean takes precedence
When the application defines its own `Omen` bean, the starter SHALL NOT create another one and SHALL ignore the preset, rule, strict and logging properties. It SHALL still register the application's instance on the client builders.

#### Scenario: Backing off
- **GIVEN** an application-defined `Omen` bean and `omen.strict.enabled=true`
- **WHEN** the context starts
- **THEN** the only `Omen` bean is the application's instance, and it is not in strict mode

#### Scenario: User instance applied to clients
- **GIVEN** an application-defined `Omen` bean with a rule (present → WARN) on `X-Api-Warn` and a listener
- **WHEN** a `RestClient` built from the context's `RestClient.Builder` receives `X-Api-Warn: retiring`
- **THEN** the application's listener receives one WARN notice

### Requirement: Presets configured from properties
The deprecation and rate-limit presets SHALL each be switched on or off with `omen.deprecation.enabled` and `omen.rate-limit.enabled`. The deprecation preset SHALL default to on and the rate-limit preset to off. Their settings SHALL be configurable with the same meaning as the preset options of the Java API: `sunset-within` and `sunset-once` for deprecation, and `below`, `level` and `once` for rate-limit.

#### Scenario: Deprecation preset off
- **GIVEN** `omen.deprecation.enabled=false`
- **WHEN** a response carries `Deprecation: @1688169599`
- **THEN** no notice is produced

#### Scenario: Sunset window
- **GIVEN** `omen.deprecation.sunset-within=90d`
- **WHEN** a response carries a `Sunset` date 60 days from now
- **THEN** an ERROR notice is produced

#### Scenario: Rate-limit preset opt-in
- **GIVEN** `omen.rate-limit.enabled=true`
- **WHEN** a response carries `RateLimit-Remaining: 3`
- **THEN** a WARN notice from rule `rate-limit` is produced

#### Scenario: Rate-limit threshold and level
- **GIVEN** `omen.rate-limit.enabled=true`, `omen.rate-limit.below=50` and `omen.rate-limit.level=info`
- **WHEN** a response carries `RateLimit-Remaining: 40`
- **THEN** an INFO notice is produced, and a response with `RateLimit-Remaining: 60` produces none

#### Scenario: Rate-limit once
- **GIVEN** `omen.rate-limit.enabled=true` and `omen.rate-limit.once=true`
- **WHEN** two responses from the same endpoint carry `RateLimit-Remaining: 3`
- **THEN** exactly one notice is produced

### Requirement: Custom rules from properties
Each entry `omen.rules.<id>` SHALL define one header rule with identifier `<id>` on the header named by `header`. It SHALL have an ordered list of `branches`, evaluated like a rule built in Java: the first branch whose condition holds wins. Each branch SHALL set one condition, a `level`, and `once`, which defaults to true.

#### Scenario: Escalating branches
- **GIVEN** a rule `retirement` on header `X-Api-Retirement` with branches `date-in-past` → ERROR, `date-within: 30d` → WARN and `present` → INFO
- **WHEN** responses carry a retirement date in the past, one 10 days ahead, and one 100 days ahead
- **THEN** they produce, from rule `retirement`, an ERROR, a WARN and an INFO notice respectively

#### Scenario: Every condition is available
- **WHEN** rules use each of the conditions `present: true`, `equals: on`, `matches: v1\..*`, `date-within: 7d`, `date-in-past: true` and `below: 5`
- **THEN** each behaves as the matching Java condition (`whenPresent`, `whenEquals`, `whenMatches`, `whenDateWithin`, `whenDateInPast`, `whenBelow`) does on the same response

#### Scenario: Always instead of once
- **GIVEN** a branch with `once: false`
- **WHEN** two responses from the same endpoint match it
- **THEN** two notices are produced

#### Scenario: Rules alongside presets
- **GIVEN** a custom rule and both presets enabled (`omen.rate-limit.enabled=true`)
- **WHEN** one response matches all three
- **THEN** one notice is produced for each of the three rules

### Requirement: Invalid rule configuration fails startup
The application context SHALL fail to start when a rule configuration is invalid. Each failure message SHALL name the offending property. Invalid configurations are:
- a rule without `header` or without branches;
- a branch with no condition, or with more than one condition;
- a branch without `level`;
- an invalid regular expression;
- a rule id that clashes with an enabled preset's id.

#### Scenario: Two conditions in one branch
- **GIVEN** `omen.rules.flag.branches[0]` sets both `present: true` and `equals: on`
- **WHEN** the context starts
- **THEN** startup fails with a message naming `omen.rules.flag.branches[0]`

#### Scenario: Missing header
- **GIVEN** `omen.rules.flag` has branches but no `header`
- **WHEN** the context starts
- **THEN** startup fails with a message naming `omen.rules.flag.header`

#### Scenario: Id clash with a preset
- **GIVEN** a rule named `deprecation` while the deprecation preset is enabled
- **WHEN** the context starts
- **THEN** startup fails with a message naming `omen.rules.deprecation`

### Requirement: Strict mode and logging from properties
`omen.strict.enabled` SHALL turn strict mode on. `omen.strict.minimum-level` SHALL set the lowest level that fails a call, defaulting to WARN. `omen.logging=false` SHALL stop Omen logging notices, while listeners still receive them.

#### Scenario: Strict mode fails the call
- **GIVEN** `omen.strict.enabled=true`
- **WHEN** a `RestClient` built from the context's builder receives `Deprecation: @1688169599`
- **THEN** the call throws Omen's strict-mode exception

#### Scenario: Minimum level
- **GIVEN** `omen.strict.enabled=true` and `omen.strict.minimum-level=error`
- **WHEN** a response produces only a WARN notice
- **THEN** the call returns normally

#### Scenario: Logging off
- **GIVEN** `omen.logging=false` and a `NoticeListener` bean
- **WHEN** a response produces a notice
- **THEN** nothing is logged under logger `ch.fasteque.omen`, and the listener receives the notice

### Requirement: Listener beans receive notices
Every `NoticeListener` bean in the context SHALL be registered on the auto-configured `Omen` instance, in the context's bean order. The starter SHALL NOT add listener beans to an application-defined `Omen` bean.

#### Scenario: Two listener beans
- **GIVEN** two `NoticeListener` beans, ordered first and second
- **WHEN** a response produces one notice
- **THEN** both receive it, first before second

#### Scenario: No listener beans
- **WHEN** the context has no `NoticeListener` bean
- **THEN** the `Omen` bean is still created and logs notices

### Requirement: Client builders carry Omen
When the starter is enabled and the context has a single `Omen` bean, every client built from Boot's builders SHALL evaluate its responses with that bean, through the existing `omen-spring` adapters. This SHALL cover `RestClient.Builder`, `RestTemplateBuilder` and `WebClient.Builder`. Each adapter SHALL be registered exactly once per built client.

#### Scenario: RestClient
- **GIVEN** a rule (present → WARN) on `X-Api-Warn` configured through properties and a `NoticeListener` bean
- **WHEN** a `RestClient` built from the context's `RestClient.Builder` receives `X-Api-Warn: retiring`
- **THEN** the listener receives exactly one WARN notice

#### Scenario: RestTemplate
- **GIVEN** the same configuration
- **WHEN** a `RestTemplate` built from the context's `RestTemplateBuilder` receives `X-Api-Warn: retiring`
- **THEN** the listener receives exactly one WARN notice

#### Scenario: WebClient
- **GIVEN** the same configuration
- **WHEN** a `WebClient` built from the context's `WebClient.Builder` receives `X-Api-Warn: retiring`
- **THEN** the listener receives exactly one WARN notice

#### Scenario: Clients built by hand are untouched
- **WHEN** the application builds a `RestClient` with `RestClient.create()` instead of the context's builder
- **THEN** that client carries no Omen interceptor

### Requirement: Client stacks are optional
The starter SHALL start in an application that has only some client stacks on its classpath, and SHALL register Omen only on the builders that are present. An application without Boot's reactive client support SHALL need neither WebFlux nor Reactor. An application without Boot's blocking client support SHALL need no blocking-client classes.

#### Scenario: Blocking clients only
- **GIVEN** a class loader that hides Spring WebFlux, Reactor and Boot's `WebClient` support
- **WHEN** the context starts
- **THEN** it starts without error, and the `RestClient` and `RestTemplate` builders carry Omen

#### Scenario: Reactive client only
- **GIVEN** a class loader that hides Boot's `RestClient` and `RestTemplate` support
- **WHEN** the context starts
- **THEN** it starts without error, and the `WebClient.Builder` carries Omen

#### Scenario: No client stack
- **GIVEN** a class loader that hides Boot's support for both client stacks
- **WHEN** the context starts
- **THEN** it starts without error and contains the `Omen` bean

### Requirement: Calls unchanged outside strict mode
Outside strict mode, adding the starter SHALL NOT change the requests a client sends, the responses it returns, or whether a call succeeds or fails, compared with the same client built without the starter.

#### Scenario: Response body and status kept
- **GIVEN** a `RestClient` from the context's builder, and a response with status 404, a matching header and a body
- **WHEN** the call is made
- **THEN** it fails with the same exception type and the same response body as without the starter, and one notice is produced

### Requirement: Configuration metadata
The published starter SHALL contain Spring Boot configuration metadata for every `omen.*` property, with its type, its default value where it has one, and a description. Properties with a fixed set of values, the levels, SHALL list those values.

#### Scenario: Metadata present
- **WHEN** the starter jar's `META-INF/spring-configuration-metadata.json` is read
- **THEN** it describes `omen.enabled`, `omen.logging`, `omen.strict.enabled`, `omen.strict.minimum-level`, `omen.deprecation.*`, `omen.rate-limit.*`, `omen.rules.*`, `omen.metrics.enabled` and `omen.metrics.endpoint-tag`, each with a description

#### Scenario: Defaults documented
- **WHEN** the metadata entries for `omen.rate-limit.below`, `omen.rate-limit.enabled` and `omen.deprecation.enabled` are read
- **THEN** their default values are 10, false and true

#### Scenario: Metrics defaults documented
- **WHEN** the metadata entries for `omen.metrics.enabled` and `omen.metrics.endpoint-tag` are read
- **THEN** their default values are true and false

### Requirement: Metrics registered automatically
When Micrometer is on the classpath and the context has a `MeterRegistry` bean, the auto-configured `Omen` SHALL record the `omen.matches` counter, defined by the micrometer-metrics capability, in that registry. Setting `omen.metrics.enabled=false` or `omen.enabled=false` SHALL turn the metrics off. `omen.metrics.endpoint-tag=true` SHALL add the opt-in endpoint tag.

#### Scenario: Counter with Spring Boot metrics
- **GIVEN** Spring Boot's metrics auto-configuration with a simple registry, and the starter with no `omen.*` properties
- **WHEN** a `RestClient` built from the context's builder receives `Deprecation: @1688169599` twice from the same endpoint
- **THEN** the context's `MeterRegistry` has `omen.matches` with tags `rule=deprecation`, `level=warn` and `host=<the server's host>`, and count 2

#### Scenario: Metrics switched off
- **GIVEN** the same context with `omen.metrics.enabled=false`
- **WHEN** a matching response is evaluated
- **THEN** the registry contains no `omen.matches` meter, and notices are still logged

#### Scenario: Endpoint tag from properties
- **GIVEN** `omen.metrics.endpoint-tag=true`
- **WHEN** a matching response for `GET /v1/users/42` is evaluated
- **THEN** the counter carries `endpoint=GET <host>/v1/users/{id}`

#### Scenario: No meter registry
- **GIVEN** Micrometer on the classpath but no `MeterRegistry` bean
- **WHEN** the context starts
- **THEN** it starts without error and the `Omen` bean evaluates responses as before

#### Scenario: Micrometer absent
- **GIVEN** a class loader that hides Micrometer
- **WHEN** the context starts
- **THEN** it starts without error and contains the `Omen` bean

#### Scenario: User-defined Omen bean
- **GIVEN** an application-defined `Omen` bean and a `MeterRegistry` bean
- **WHEN** the context starts
- **THEN** the starter does not change the application's instance, and the metrics listener is available as a bean, so the application can add it with `matchListener(...)`

### Requirement: Match listener beans receive every match
Every match listener bean in the context SHALL be registered on the auto-configured `Omen` instance, in the context's bean order. The starter SHALL NOT add match listener beans to an application-defined `Omen` bean.

#### Scenario: Application match listener bean
- **GIVEN** an application-defined match listener bean and a rule (present → WARN, once)
- **WHEN** two responses from the same endpoint carry the header
- **THEN** the match listener bean receives two notices
