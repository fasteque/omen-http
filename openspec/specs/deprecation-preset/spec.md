# deprecation-preset Specification

## Purpose

Provides a ready-made rule that reads the `Deprecation` (RFC 9745), `Sunset` (RFC 8594) and related `Link` headers and escalates from INFO to WARN to ERROR as an API approaches end of life.

## Requirements

### Requirement: Deprecation header formats
The preset SHALL read the `Deprecation` header as an RFC 9745 structured-field date (`@` epoch seconds), as an HTTP-date, or as the legacy token `true` (case-insensitive), which means "deprecated, date unknown". Any other value SHALL be treated as malformed and ignored.

#### Scenario: RFC 9745 date
- **WHEN** the response has `Deprecation: @1688169599`
- **THEN** the deprecation date is 2023-06-30T23:59:59Z

#### Scenario: HTTP-date seen in practice
- **WHEN** the response has `Deprecation: Fri, 30 Jun 2023 23:59:59 GMT`
- **THEN** the deprecation date is 2023-06-30T23:59:59Z

#### Scenario: Legacy true
- **WHEN** the response has `Deprecation: true`
- **THEN** the resource is treated as already deprecated with no date

#### Scenario: Malformed
- **WHEN** the response has `Deprecation: yes please` and no `Sunset`
- **THEN** no notice is emitted and no exception is thrown

### Requirement: Sunset header format
The preset SHALL read the `Sunset` header as an HTTP-date. Any other value SHALL be treated as malformed and ignored.

#### Scenario: Sunset parsed
- **WHEN** the response has `Sunset: Sat, 31 Dec 2050 23:59:59 GMT`
- **THEN** the sunset date is 2050-12-31T23:59:59Z

### Requirement: Link relations
The preset SHALL extract target URIs from `Link` headers whose relation types include `deprecation`, `sunset` or `successor-version` (case-insensitive; relation lists and multiple link values allowed), resolve relative targets against the request URI, and add them to notice attributes. `Link` alone SHALL NOT trigger a notice.

#### Scenario: Successor and policy links
- **GIVEN** a request to `https://api.example.com/v1/users`
- **WHEN** the response has `Deprecation: @1688169599` and `Link: <https://developer.example.com/deprecation>; rel="deprecation", </v2/users>; rel="successor-version"`
- **THEN** the notice attributes contain `link.deprecation` = `https://developer.example.com/deprecation` and `link.successor-version` = `https://api.example.com/v2/users`

#### Scenario: Link without lifecycle headers
- **WHEN** the response has only `Link: <https://example.com/d>; rel="deprecation"`
- **THEN** no notice is emitted

### Requirement: Default escalation
The preset SHALL emit at most one notice per response, choosing the first that applies: ERROR (once) when a sunset date is within the sunset window (default 30 days) or has passed; WARN (once) when the resource is deprecated now (date at or before now, or `true`); INFO (once) when the deprecation date is in the future; INFO (once) when only a sunset date beyond the window is announced.

#### Scenario: Future deprecation
- **GIVEN** now is 2026-11-22T00:00:00Z
- **WHEN** the response has `Deprecation: @1830297600` (2028-01-01) and no `Sunset`
- **THEN** one INFO notice is emitted, and repeats for the same endpoint are suppressed

#### Scenario: Deprecated now
- **GIVEN** now is 2026-11-22T00:00:00Z
- **WHEN** the response has `Deprecation: @1688169599` and `Sunset: Sat, 31 Dec 2050 23:59:59 GMT`
- **THEN** one WARN notice is emitted, and repeats for the same endpoint are suppressed

#### Scenario: Sunset within window
- **GIVEN** now is 2026-11-22T00:00:00Z
- **WHEN** the response has `Deprecation: true` and `Sunset: Tue, 15 Dec 2026 00:00:00 GMT`
- **THEN** one ERROR notice is emitted, and repeats for the same endpoint are suppressed

#### Scenario: Sunset passed
- **GIVEN** now is 2026-11-22T00:00:00Z
- **WHEN** the response has `Sunset: Sun, 01 Nov 2026 00:00:00 GMT`
- **THEN** one ERROR notice is emitted

#### Scenario: Sunset announced far ahead without Deprecation
- **GIVEN** now is 2026-11-22T00:00:00Z
- **WHEN** the response has only `Sunset: Sat, 31 Dec 2050 23:59:59 GMT`
- **THEN** one INFO notice is emitted once

### Requirement: Preset configuration
Users SHALL be able to change the sunset window and the rule identifier (default `deprecation`), and to make the ERROR branch `always`.

#### Scenario: ERROR always
- **GIVEN** the preset with the ERROR branch set to `always` and now 2026-11-22T00:00:00Z
- **WHEN** the same endpoint returns `Sunset: Tue, 15 Dec 2026 00:00:00 GMT` twice
- **THEN** two ERROR notices are emitted

#### Scenario: Shorter window
- **GIVEN** the preset with a sunset window of 7 days and now 2026-11-22T00:00:00Z
- **WHEN** the sunset date is 2026-12-15
- **THEN** no ERROR notice is emitted

### Requirement: Notice attributes
Deprecation preset notices SHALL include, when known, attributes `deprecation` (ISO-8601 instant, or `true`), `sunset` (ISO-8601 instant) and the extracted `link.*` targets, and a message that names the successor link when one is present.

#### Scenario: Attributes present
- **WHEN** a notice is emitted for `Deprecation: @1688169599`
- **THEN** its `deprecation` attribute is `2023-06-30T23:59:59Z`
