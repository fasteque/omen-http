# rule-actions Specification

## Purpose

Defines what Omen does when a rule matches a response: the notice it produces, logging, listeners, warn-once behaviour, strict mode for tests and CI, and the guarantee that Omen otherwise never affects the call.

## Requirements

### Requirement: Notice content
Each match SHALL produce a notice carrying the rule identifier, level, header name, the header values that were inspected, request method, request URI, response status, de-duplication key, the evaluation instant from the injected clock, a human-readable message, and a read-only map of rule-specific attributes.

#### Scenario: Custom rule notice
- **GIVEN** a rule on `X-Api-Warn` with branch (present → WARN)
- **WHEN** `GET https://api.example.com/v1/users/42` returns 200 with `X-Api-Warn: retiring`
- **THEN** the notice has rule `x-api-warn`, level WARN, header `X-Api-Warn`, values [`retiring`], method `GET`, status 200 and key `GET api.example.com/v1/users/{id}`

### Requirement: Levels
Branches SHALL use one of the levels DEBUG, INFO, WARN or ERROR. Logged notices SHALL be written through the JDK platform logger (`System.Logger`) named `ch.fasteque.omen` at the corresponding platform level, so they reach SLF4J or Log4j when a bridge is present.

#### Scenario: ERROR branch
- **WHEN** a branch with level ERROR matches
- **THEN** one record at `System.Logger.Level.ERROR` is written to logger `ch.fasteque.omen` containing the notice message

### Requirement: Once or always
Each branch SHALL be either `once` (the default) or `always`. A `once` branch SHALL emit its notice only the first time its de-duplication key is seen in the Omen instance; a suppressed repeat SHALL NOT be logged, delivered to notice listeners or returned from evaluation. Match listeners SHALL still receive it.

#### Scenario: Once suppresses repeats
- **GIVEN** a branch (present → WARN) with no frequency specified
- **WHEN** the same endpoint returns the header three times
- **THEN** exactly one notice is logged, delivered and returned

#### Scenario: Always repeats
- **GIVEN** a branch (present → WARN, always)
- **WHEN** the same endpoint returns the header three times
- **THEN** three notices are logged, delivered and returned

#### Scenario: Escalation is not suppressed by a lower level
- **GIVEN** a rule with branches (within 30 days → ERROR, once), (present → WARN, once) that has already emitted WARN for an endpoint
- **WHEN** the sunset date for that endpoint comes within 30 days
- **THEN** an ERROR notice is emitted once

#### Scenario: Repeats still reach match listeners
- **GIVEN** a branch (present → WARN) with no frequency specified, a notice listener and a match listener
- **WHEN** the same endpoint returns the header three times
- **THEN** the notice listener is called once and the match listener three times

### Requirement: Listeners
Users SHALL be able to register listeners on the Omen instance, receiving every emitted notice, and on an individual rule, receiving that rule's notices. Listeners SHALL be called synchronously on the evaluating thread, after logging, in registration order (instance listeners before rule listeners).

#### Scenario: Instance listener
- **GIVEN** an instance listener and two matching rules
- **WHEN** a response is evaluated
- **THEN** the listener is called twice, once per notice, in rule order

### Requirement: Listener failures are contained
An exception thrown by a listener SHALL NOT propagate out of evaluation and SHALL NOT prevent other listeners from being called. Omen SHALL log the failure at WARN at most once per listener and rule.

#### Scenario: Failing listener
- **GIVEN** listener L1 that throws and listener L2 registered after it
- **WHEN** a rule matches
- **THEN** evaluation returns normally, L2 receives the notice, and one WARN record reports L1's failure

### Requirement: Logging can be turned off
Users SHALL be able to build Omen with notice logging disabled, in which case notices are only delivered to listeners and returned from evaluation. DEBUG diagnostics about malformed headers SHALL still be logged.

#### Scenario: Listener-only
- **GIVEN** Omen built with logging disabled and an instance listener
- **WHEN** a rule matches
- **THEN** no notice record is logged and the listener receives the notice

### Requirement: Strict mode
When built in strict mode, evaluation SHALL, after all rules are evaluated and listeners notified, throw an Omen strict-mode exception carrying every notice of that response at or above the configured minimum level (default WARN), instead of logging those notices. For those notices `once` SHALL be ignored, so every matching response fails.

#### Scenario: Matching response fails
- **GIVEN** Omen in strict mode with a rule (present → WARN) on `X-Api-Warn`
- **WHEN** a response with `X-Api-Warn: retiring` is evaluated
- **THEN** a strict-mode exception is thrown whose notices contain that WARN notice, and no notice record is logged

#### Scenario: Below default threshold does not fail
- **GIVEN** Omen in strict mode with the default minimum level
- **WHEN** only an INFO notice is produced
- **THEN** no exception is thrown and the INFO notice is logged normally

#### Scenario: Lower minimum level
- **GIVEN** Omen in strict mode with minimum level DEBUG
- **WHEN** only an INFO notice is produced
- **THEN** a strict-mode exception carrying the INFO notice is thrown

#### Scenario: Every repeat fails
- **GIVEN** strict mode and a branch marked `once`
- **WHEN** the same endpoint matches twice
- **THEN** both evaluations throw

#### Scenario: Malformed header in strict mode
- **WHEN** strict mode is on and the only finding is an unparseable header
- **THEN** no exception is thrown

### Requirement: Read-only outside strict mode
Outside strict mode, evaluation SHALL NOT throw, SHALL NOT modify the supplied headers or any request or response data, and SHALL contain any unexpected internal failure by logging it at WARN at most once per rule.

#### Scenario: Unexpected failure
- **GIVEN** a rule whose evaluation hits an unexpected runtime error
- **WHEN** a response is evaluated outside strict mode
- **THEN** evaluation returns normally with the notices of the other rules, and one WARN record is logged

#### Scenario: Headers untouched
- **WHEN** a response is evaluated with a mutable header map
- **THEN** the map's contents are identical before and after evaluation

### Requirement: Match listeners
Users SHALL be able to register match listeners on the Omen instance. Each SHALL be called for every rule match with the notice that match produces, whether or not `once` suppresses it, and in strict mode as well. Match listeners SHALL be called synchronously on the evaluating thread, in registration order, before the `once` check, logging and notice listeners. Match listeners and notice listeners SHALL be distinct types, so a match listener cannot be registered as a notice listener.

#### Scenario: Every match is delivered
- **GIVEN** a match listener and a rule (present → WARN, once)
- **WHEN** two responses from the same endpoint carry the header
- **THEN** the match listener receives two notices with the same rule id, level and endpoint key, and evaluation returns one notice in total

#### Scenario: Called before notice listeners
- **GIVEN** a match listener and a notice listener that both record the order of calls
- **WHEN** a response produces one notice
- **THEN** the match listener is recorded before the notice listener

#### Scenario: Strict mode
- **GIVEN** Omen in strict mode and a match listener
- **WHEN** a response produces a WARN notice
- **THEN** the match listener receives it before evaluation throws the strict-mode exception

#### Scenario: No match
- **WHEN** a response matches no rule
- **THEN** no match listener is called

### Requirement: Match listener failures are contained
An exception thrown by a match listener SHALL NOT propagate out of evaluation. It SHALL NOT prevent other match listeners, logging or notice listeners from running, and SHALL NOT change which notices are emitted or returned. Omen SHALL log the failure at WARN at most once per match listener and rule.

#### Scenario: Throwing match listener
- **GIVEN** a match listener that throws on every call, a second match listener and a notice listener
- **WHEN** two matching responses are evaluated outside strict mode
- **THEN** evaluation returns normally both times, the second match listener and the notice listener are called, and exactly one WARN record about the failing listener is logged
