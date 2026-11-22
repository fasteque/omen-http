# notice-deduplication Specification

## Purpose

Defines when two matches count as the same occurrence for `once` branches, so that Omen warns once per endpoint instead of once per request, with bounded memory.

## Requirements

### Requirement: De-duplication scope
A `once` branch SHALL be suppressed only for a repeat with the same rule identifier, the same branch level and the same endpoint key, within the same Omen instance. Different rules, levels, endpoints or Omen instances SHALL NOT suppress each other.

#### Scenario: Different endpoints
- **GIVEN** a `once` branch
- **WHEN** it matches `GET /v1/users/1` and then `GET /v1/orders/1`
- **THEN** two notices are emitted

#### Scenario: Different methods
- **GIVEN** a `once` branch
- **WHEN** it matches `GET /v1/users` and then `POST /v1/users`
- **THEN** two notices are emitted

#### Scenario: Separate instances
- **WHEN** two Omen instances with the same `once` rule see the same endpoint
- **THEN** each emits one notice

### Requirement: Default endpoint key
The default endpoint key SHALL be the upper-cased method, a space, the lower-cased host (with the port only when it is not the scheme default), and the normalized path. Normalization SHALL drop query and fragment, replace every path segment that is all decimal digits or a UUID with `{id}`, remove a trailing slash, and use `/` for an empty path.

#### Scenario: Numeric and UUID segments collapse
- **WHEN** the requests are `GET https://API.example.com/v1/users/42/keys/3f2b8c9e-1d4a-4e5f-9a7b-0c1d2e3f4a5b?x=1` and `get https://api.example.com/v1/users/7/keys/00000000-0000-0000-0000-000000000000/`
- **THEN** both have key `GET api.example.com/v1/users/{id}/keys/{id}`

#### Scenario: Non-default port kept
- **WHEN** the request is `GET http://localhost:8080/health`
- **THEN** the key is `GET localhost:8080/health`

#### Scenario: Mixed segment kept
- **WHEN** the request path is `/v2/items/abc123`
- **THEN** the segment `abc123` is not replaced

### Requirement: Pluggable key function
Users SHALL be able to replace the endpoint key function with their own function of request method and URI. The rule identifier and level SHALL still be part of the de-duplication scope.

#### Scenario: Host-only key
- **GIVEN** a key function returning only the host
- **WHEN** a `once` branch matches `/a` and `/b` on the same host
- **THEN** one notice is emitted and its key is the host

### Requirement: Bounded store
The set of seen keys SHALL be bounded by a configurable number of entries (default 10,000; must be positive), exceeded at most transiently by keys being added concurrently. When adding a key would exceed the bound, Omen SHALL discard all remembered keys, log that at DEBUG, and continue, accepting that notices may be emitted again.

#### Scenario: Bound reached
- **GIVEN** a bound of 2 and a `once` branch
- **WHEN** endpoints A, B, C, then A match in that order
- **THEN** four notices are emitted, because remembering C cleared A

#### Scenario: Invalid bound
- **WHEN** Omen is built with a bound of 0
- **THEN** building fails with an illegal-argument error

### Requirement: Atomic first occurrence
Deciding whether a key was already seen SHALL be atomic, so concurrent first occurrences of the same key emit exactly one notice.

#### Scenario: Race on first sight
- **WHEN** 16 threads match the same `once` branch for the same endpoint at the same moment
- **THEN** exactly one notice is emitted
