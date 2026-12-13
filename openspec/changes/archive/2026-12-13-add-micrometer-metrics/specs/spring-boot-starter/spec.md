# Spec Delta

## MODIFIED Requirements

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

## ADDED Requirements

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
