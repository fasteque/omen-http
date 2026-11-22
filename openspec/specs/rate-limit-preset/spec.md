# rate-limit-preset Specification

## Purpose

Provides a ready-made rule that warns when an API's remaining request quota drops below a threshold, understanding the common legacy headers and the current IETF RateLimit header format.

## Requirements

### Requirement: Remaining-quota sources
The preset SHALL read the remaining quota from `X-RateLimit-Remaining` (integer), `RateLimit-Remaining` (integer, earlier IETF drafts) and `RateLimit` (current IETF draft: a structured-field list of policy items carrying the remaining quota in the `r` parameter). When several sources or several `RateLimit` items are present, the lowest remaining value SHALL be used.

#### Scenario: Legacy header
- **WHEN** the response has `X-RateLimit-Remaining: 3`
- **THEN** the remaining quota is 3

#### Scenario: Earlier draft header
- **WHEN** the response has `RateLimit-Remaining: 7`
- **THEN** the remaining quota is 7

#### Scenario: Current draft, several policies
- **WHEN** the response has `RateLimit: "burst";r=40;t=1, "daily";r=5;t=3600`
- **THEN** the remaining quota is 5 from policy `daily`

#### Scenario: Malformed source ignored
- **WHEN** the response has `X-RateLimit-Remaining: lots` and `RateLimit-Remaining: 4`
- **THEN** the remaining quota is 4 and no exception is thrown

#### Scenario: No source
- **WHEN** no rate-limit header is present
- **THEN** no notice is emitted

#### Scenario: RateLimit-Policy ignored
- **WHEN** the response has `RateLimit: "daily";r=50;t=60` and `RateLimit-Policy: "daily";q=1000;w=86400`, with the default threshold
- **THEN** the remaining quota is 50, no notice is emitted, and `RateLimit-Policy` affects neither the decision nor the attributes

### Requirement: Threshold
The preset SHALL emit a WARN notice (always, overriding the general `once` default) when the remaining quota is strictly below the configured absolute threshold N (default 10). Users SHALL be able to change N, make the branch `once`, or change its level. The threshold is absolute only.

#### Scenario: Below default threshold
- **WHEN** the remaining quota is 9 and the preset uses defaults
- **THEN** one WARN notice is emitted for every such response

#### Scenario: At threshold
- **WHEN** the remaining quota is 10 and the preset uses defaults
- **THEN** no notice is emitted

#### Scenario: Custom threshold
- **GIVEN** the preset configured with threshold 100
- **WHEN** the remaining quota is 50
- **THEN** a WARN notice is emitted

### Requirement: Rate-limit notice attributes
Rate-limit notices SHALL include attributes `remaining`, `source` (the header the lowest value came from), and, when the lowest value came from a `RateLimit` item, `reset` (seconds, from `t`) and `policy` (the item's name). The rule identifier SHALL default to `rate-limit`.

#### Scenario: Attributes from legacy header
- **WHEN** a notice is emitted for `X-RateLimit-Remaining: 3`
- **THEN** its attributes are `remaining` = `3` and `source` = `X-RateLimit-Remaining`

#### Scenario: Attributes from current draft header
- **WHEN** a notice is emitted for `RateLimit: "daily";r=5;t=3600`
- **THEN** its attributes are `remaining` = `5`, `source` = `RateLimit`, `reset` = `3600` and `policy` = `daily`
