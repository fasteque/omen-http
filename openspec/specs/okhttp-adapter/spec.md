# okhttp-adapter Specification

## Purpose

Lets OkHttp-based clients (including Retrofit and OpenAPI-generated clients) run every response through Omen's rules by adding one interceptor, without Omen ever affecting the call outside strict mode.

## Requirements

### Requirement: Every response is evaluated
The OkHttp adapter SHALL evaluate every response that passes through it with the Omen instance it was created with, exactly once per response it handles. The evaluated description SHALL use the method and URL of the request that produced that response, the response status code, and the response headers.

#### Scenario: Matching header produces a notice
- **GIVEN** an OkHttp client with the adapter and an Omen rule (present → WARN) on `X-Api-Warn` with an instance listener
- **WHEN** `GET /v1/users/42` on the mock server returns 200 with `X-Api-Warn: retiring`
- **THEN** the listener receives one notice with method `GET`, the full request URI including `/v1/users/42`, status 200 and values [`retiring`]

#### Scenario: Non-2xx responses are evaluated
- **GIVEN** the same client and rule
- **WHEN** the mock server returns 404 with `X-Api-Warn: retiring`
- **THEN** the listener receives one notice with status 404

#### Scenario: No matching header
- **WHEN** the mock server returns 200 without any watched header
- **THEN** no notice is emitted and the call completes normally

### Requirement: Header fidelity
The adapter SHALL pass every response header to Omen, including every occurrence of a repeated header in the order received, without splitting, joining or altering values.

#### Scenario: Repeated header
- **GIVEN** a rule (equals `on` → WARN) on `X-Flag`
- **WHEN** the response carries `X-Flag: off` and `X-Flag: on`
- **THEN** a notice is emitted whose values are [`off`, `on`]

#### Scenario: Value with commas kept whole
- **GIVEN** the deprecation preset
- **WHEN** the response carries `Sunset: Sat, 31 Dec 2050 23:59:59 GMT` and `Deprecation: @1688169599`
- **THEN** a notice is emitted whose attributes report the sunset date 2050-12-31T23:59:59Z

### Requirement: Position in the interceptor chain
Installed as an application interceptor, the adapter SHALL evaluate only the final response of a call, using the final request URL after redirects. Installed as a network interceptor, it SHALL evaluate each network response, including redirect responses, using that hop's request URL.

#### Scenario: Redirect as application interceptor
- **GIVEN** the adapter installed as an application interceptor
- **WHEN** `GET /old` returns 301 to `/new`, which returns 200, and both carry `X-Api-Warn` with an `always` rule
- **THEN** exactly one notice is emitted, for URI `/new` and status 200

#### Scenario: Redirect as network interceptor
- **GIVEN** the adapter installed as a network interceptor
- **WHEN** the same redirect happens
- **THEN** two notices are emitted, for `/old` with status 301 and for `/new` with status 200

### Requirement: Response passes through unchanged
Outside strict mode, the adapter SHALL return to the chain the same response it received from the rest of the chain, without reading, buffering or consuming its body and without changing its status, headers or body.

#### Scenario: Same response instance
- **GIVEN** an outer interceptor that records what the adapter returns and an inner interceptor that records what it returns to the adapter
- **WHEN** a response with a matching header passes through
- **THEN** both recorded responses are the same instance

#### Scenario: Body still readable
- **WHEN** a response with a matching header and a 1 MiB body passes through
- **THEN** the caller reads the full body, byte for byte identical to what the server sent

### Requirement: Request passes through unchanged
The adapter SHALL forward the request it receives to the rest of the chain unchanged, in every mode: same method, URL, headers and body.

#### Scenario: Server sees an identical request
- **WHEN** the same `POST` with headers and a body is sent by a client with the adapter and by one without it
- **THEN** the mock server records the same method, path, headers and body for both

### Requirement: Call outcome unchanged outside strict mode
Outside strict mode, the adapter SHALL NOT throw and SHALL NOT change whether a call succeeds or fails. Failures from the rest of the chain SHALL propagate unchanged, and a failure inside Omen or the adapter SHALL be contained and logged at WARN at most once per adapter instance.

#### Scenario: Throwing listener
- **GIVEN** an instance listener that throws on every notice
- **WHEN** a response with a matching header passes through
- **THEN** the call returns the response normally

#### Scenario: Network failure propagates as-is
- **WHEN** the mock server drops the connection after the request
- **THEN** the caller gets the same I/O exception it gets without the adapter, not one created by Omen

### Requirement: Strict-mode failure is an I/O exception
When Omen is in strict mode and evaluation fails, the adapter SHALL close the response and throw an exception that is an `IOException`, carries the failing notices in rule order, and has Omen's strict-mode exception as its cause. A synchronous call SHALL fail with that exception.

#### Scenario: Synchronous call fails
- **GIVEN** Omen in strict mode with a rule (present → WARN) on `X-Api-Warn`
- **WHEN** a synchronous call receives `X-Api-Warn: retiring`
- **THEN** the call throws the adapter's I/O exception, whose notices contain that WARN notice and whose cause is Omen's strict-mode exception

#### Scenario: Below minimum level passes
- **GIVEN** Omen in strict mode with the default minimum level WARN
- **WHEN** a response produces only an INFO notice
- **THEN** the call returns the response normally

### Requirement: Strict-mode failure in asynchronous calls
For an asynchronous call that fails in strict mode, the adapter's I/O exception SHALL be delivered to the callback's failure method, the success method SHALL NOT be called, and no uncaught exception SHALL reach the dispatcher's threads.

#### Scenario: Enqueued call fails
- **GIVEN** Omen in strict mode, a rule (present → WARN) on `X-Api-Warn`, and a dispatcher whose threads record uncaught exceptions
- **WHEN** an enqueued call receives `X-Api-Warn: retiring`
- **THEN** the callback's failure method receives the adapter's I/O exception carrying the notice, the success method is not called, and no uncaught exception is recorded

### Requirement: Strict-mode failure releases resources
After a strict-mode failure the response SHALL be closed, and the client SHALL remain usable. Installed as an application interceptor, a strict-mode failure SHALL NOT cause OkHttp to resend the request.

#### Scenario: Client usable after failure
- **GIVEN** a client in strict mode whose previous call failed
- **WHEN** a further call receives a response without watched headers
- **THEN** the call succeeds

#### Scenario: No retry
- **GIVEN** the adapter installed as an application interceptor in strict mode, on a client with retry on connection failure enabled (OkHttp's default)
- **WHEN** a call fails in strict mode
- **THEN** the mock server records exactly one request for that call
