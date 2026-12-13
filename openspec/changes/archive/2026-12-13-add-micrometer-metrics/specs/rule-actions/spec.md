# Spec Delta

## MODIFIED Requirements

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

## ADDED Requirements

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
