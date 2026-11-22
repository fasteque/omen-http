# header-rules Specification

## Purpose

Defines how users describe rules over HTTP response headers (match, condition, escalation) and how Omen evaluates a response against them, independent of any HTTP client.

## Requirements

### Requirement: Client-agnostic evaluation
Omen SHALL expose one evaluation operation that takes a response description (request method, request URI, status code, response headers as name to list of values) and applies every configured rule to it. The operation SHALL return the notices emitted for that response, in rule registration order.

#### Scenario: Two rules match one response
- **GIVEN** rules A and B registered in that order, both matching the response
- **WHEN** the response is evaluated
- **THEN** the result contains A's notice followed by B's notice

#### Scenario: Nothing matches
- **WHEN** a response is evaluated and no rule's condition holds
- **THEN** the result is empty, nothing is logged and no listener is called

### Requirement: Case-insensitive header matching
A rule SHALL match its header name case-insensitively, regardless of how the header name is cased in the response or in the rule.

#### Scenario: Different casing
- **GIVEN** a rule on `X-Api-Warn` with condition "present"
- **WHEN** the response carries `x-api-warn: soon`
- **THEN** the rule matches

### Requirement: Multiple header values
When the watched header occurs more than once, a condition SHALL hold if it holds for at least one occurrence. Omen SHALL NOT split a single header value on commas for the generic conditions.

#### Scenario: Second occurrence matches
- **GIVEN** a rule on `X-Flag` with condition "equals `on`"
- **WHEN** the response carries `X-Flag: off` and `X-Flag: on`
- **THEN** the rule matches

#### Scenario: HTTP-date with comma is one value
- **WHEN** a date condition reads `Sunset: Sat, 31 Dec 2050 23:59:59 GMT`
- **THEN** the whole value is parsed as one date

### Requirement: Presence condition
The "present" condition SHALL hold when the header occurs at least once, including with an empty value.

#### Scenario: Empty value
- **WHEN** the response carries `X-Api-Warn:` with an empty value
- **THEN** the "present" condition holds

### Requirement: Value equality condition
The "equals" condition SHALL hold when a value, with leading and trailing whitespace removed, is exactly equal (case-sensitive) to the expected string.

#### Scenario: Case differs
- **GIVEN** condition "equals `true`"
- **WHEN** the header value is `TRUE`
- **THEN** the condition does not hold

### Requirement: Regular expression condition
The "matches" condition SHALL hold when a trimmed value fully matches the configured regular expression. An invalid regular expression SHALL be rejected when the rule is built, not when a response is evaluated.

#### Scenario: Full match required
- **GIVEN** condition "matches `v[0-9]+`"
- **WHEN** the value is `v2-beta`
- **THEN** the condition does not hold

#### Scenario: Invalid pattern
- **WHEN** a rule is built with pattern `v[0-9`
- **THEN** building fails with an illegal-argument error

### Requirement: Date conditions
Date conditions SHALL parse a value as an HTTP-date (IMF-fixdate, RFC 850 and asctime forms) or an RFC 9651 structured-field date (`@` followed by epoch seconds). "Within N days" SHALL hold when the date is not before now and not after now plus N days. "In the past" SHALL hold when the date is at or before now.

#### Scenario: Within window
- **GIVEN** now is 2026-11-22T00:00:00Z and condition "within 30 days"
- **WHEN** the value is `Mon, 14 Dec 2026 00:00:00 GMT`
- **THEN** the condition holds

#### Scenario: Already passed is not within
- **GIVEN** now is 2026-11-22T00:00:00Z and condition "within 30 days"
- **WHEN** the value is `Sun, 01 Nov 2026 00:00:00 GMT`
- **THEN** "within 30 days" does not hold and "in the past" holds

#### Scenario: Structured date
- **GIVEN** now is 2026-11-22T00:00:00Z and condition "in the past"
- **WHEN** the value is `@1688169599`
- **THEN** the condition holds

### Requirement: Numeric condition
The "below N" condition SHALL hold when a trimmed value parses as a base-10 integer strictly less than N.

#### Scenario: Equal is not below
- **GIVEN** condition "below 10"
- **WHEN** the value is `10`
- **THEN** the condition does not hold

#### Scenario: Below
- **GIVEN** condition "below 10"
- **WHEN** the value is `3`
- **THEN** the condition holds

### Requirement: Escalation within a rule
A rule SHALL hold an ordered list of branches, each a condition mapped to an action. On evaluation the first branch whose condition holds SHALL produce the rule's notice and later branches SHALL be ignored, so a rule emits at most one notice per response.

#### Scenario: Most severe branch first
- **GIVEN** a rule on `Sunset` with branches (within 30 days → ERROR), (present → WARN)
- **WHEN** the sunset date is in 5 days
- **THEN** exactly one notice at ERROR is emitted

#### Scenario: Falls through to later branch
- **GIVEN** the same rule
- **WHEN** the sunset date is in 200 days
- **THEN** exactly one notice at WARN is emitted

#### Scenario: OR through branches
- **GIVEN** a rule on `Sunset` with branches (within 30 days → ERROR), (in the past → ERROR) and no condition combinators
- **WHEN** the sunset date is 10 days ago
- **THEN** exactly one notice at ERROR is emitted

### Requirement: Rule identity
Every rule SHALL have an identifier, defaulting to the lower-cased header name for single-header rules, that appears in its notices. Registering two rules with the same identifier in one Omen instance SHALL fail at build time.

#### Scenario: Duplicate identifier
- **WHEN** two rules both identified `x-api-warn` are registered on one builder
- **THEN** building the Omen instance fails with an illegal-state error naming the identifier

### Requirement: Malformed header values never throw
A value a condition cannot parse SHALL make that condition not hold for that value. Omen SHALL log the problem at DEBUG at most once per rule, header and endpoint, and SHALL NOT throw, in any mode, including strict mode.

#### Scenario: Garbage date
- **GIVEN** a rule on `Sunset` with condition "in the past", in strict mode
- **WHEN** the value is `next tuesday`
- **THEN** the condition does not hold, no exception is thrown, and one DEBUG record is logged

#### Scenario: Repeated garbage
- **WHEN** the same malformed value arrives 100 times for the same endpoint
- **THEN** only one DEBUG record is logged for it

### Requirement: Injectable clock
All time-dependent evaluation SHALL use a clock that can be supplied when building Omen, defaulting to the system UTC clock.

#### Scenario: Fixed clock
- **GIVEN** Omen built with a clock fixed at 2050-01-01T00:00:00Z
- **WHEN** a `Sunset` of `Sat, 31 Dec 2050 23:59:59 GMT` is evaluated with "in the past"
- **THEN** the condition does not hold

### Requirement: Thread-safe evaluation
A built Omen instance SHALL be immutable in configuration and safe to evaluate from many threads concurrently.

#### Scenario: Concurrent evaluation
- **WHEN** 16 threads evaluate matching responses for the same endpoint concurrently against a rule with a `once` action
- **THEN** no exception occurs and exactly one notice is emitted in total
