# micrometer-metrics Specification

## Purpose

Turns Omen matches into Micrometer metrics, so teams can graph and alert on how often their application still calls deprecated or rate-limited APIs. The metrics count every match, even when Omen logs it only once.

## Requirements

### Requirement: Counter per match
The metrics listener, registered on an Omen instance with a meter registry, SHALL increment the counter `omen.matches` by one for every rule match in every evaluated response. That includes repeats that `once` keeps out of logs, notice listeners and the returned notices. A response matching several rules SHALL increment the counter once per matching rule.

#### Scenario: Repeats are counted
- **GIVEN** a rule (present → WARN, once) on `X-Api-Warn`, and the metrics listener on a registry
- **WHEN** the same endpoint returns `X-Api-Warn: retiring` three times
- **THEN** exactly one notice is logged, and `omen.matches` with tag `rule=<that rule id>` has count 3

#### Scenario: One increment per matching rule
- **GIVEN** the deprecation preset, a rule (present → WARN) on `X-Api-Warn`, and the metrics listener
- **WHEN** one response carries both `Deprecation: @1688169599` and `X-Api-Warn: retiring`
- **THEN** the `omen.matches` counters for rule `deprecation` and for the custom rule each have count 1

#### Scenario: No match, no increment
- **WHEN** a response matches no rule
- **THEN** no `omen.matches` counter is created or incremented

### Requirement: Default tags
Each increment SHALL carry exactly these tags:
- `rule`: the rule identifier;
- `level`: the notice level in lower case;
- `host`: the request URI's host in lower case, or `none` when the URI has no host.

By default the counter SHALL carry no tag derived from the request path, query, method, status or header values.

#### Scenario: Tags of a deprecation match
- **WHEN** `GET https://API.example.com/v1/users/42` returns `Deprecation: @1688169599`
- **THEN** the incremented counter is `omen.matches` with exactly the tags `rule=deprecation`, `level=warn` and `host=api.example.com`

#### Scenario: Paths do not create new series
- **WHEN** matching responses come from `/v1/users/1`, `/v1/users/2` and `/v1/orders` on the same host, all for the same rule and level
- **THEN** a single `omen.matches` series with count 3 exists

#### Scenario: Relative URI
- **WHEN** a matching response has a request URI without a host
- **THEN** the increment carries `host=none`

### Requirement: Opt-in endpoint tag
The metrics listener SHALL offer an option, off by default, that adds the tag `endpoint`. Its value SHALL be the notice's endpoint key, the same key that `once` de-duplication uses: by default the method, host and normalized path, with numeric and UUID segments replaced by `{id}`.

#### Scenario: Endpoint tag on
- **GIVEN** the metrics listener with the endpoint tag enabled
- **WHEN** matching responses come from `GET /v1/users/1` and `GET /v1/users/2` on `api.example.com`
- **THEN** one series exists with tag `endpoint=GET api.example.com/v1/users/{id}` and count 2

#### Scenario: Endpoint tag off by default
- **WHEN** the metrics listener is created without options and a matching response is evaluated
- **THEN** the counter has no `endpoint` tag

### Requirement: Metrics never affect the call
A failure while recording a metric SHALL be contained like any listener failure. It SHALL NOT propagate out of evaluation, SHALL NOT stop logging, notice listeners or other match listeners, and SHALL NOT change a call's outcome. Outside strict mode, requests and responses SHALL stay unchanged.

#### Scenario: Failing registry
- **GIVEN** the metrics listener on a registry whose counter increments throw
- **WHEN** a matching response is evaluated outside strict mode
- **THEN** evaluation returns the notice normally, and the notice is logged and delivered to notice listeners

#### Scenario: Strict mode still counts
- **GIVEN** Omen in strict mode and the metrics listener
- **WHEN** a response produces a WARN notice
- **THEN** evaluation throws Omen's strict-mode exception, and `omen.matches` with `level=warn` has count 1

### Requirement: Application supplies Micrometer
The metrics module SHALL work with the Micrometer version the application provides. It SHALL NOT bring a Micrometer artifact of its own.

#### Scenario: Recording into the application's registry
- **GIVEN** an application that depends on `micrometer-core` and the metrics module
- **WHEN** it registers the metrics listener with its `MeterRegistry` and evaluates a matching response
- **THEN** the counter appears in that registry
