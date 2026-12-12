# spring-adapter Specification

## Purpose

Lets Spring applications run every response of `RestTemplate`, `RestClient` and `WebClient` through Omen's rules by registering one interceptor or filter, without Omen ever affecting the call outside strict mode.

## Requirements

### Requirement: Blocking clients evaluate every response
The Spring blocking-client adapter, registered as an interceptor on `RestTemplate` or `RestClient`, SHALL evaluate every response exactly once with the Omen instance it was created with. It SHALL use the request method and URI as the client sent them, the response status code, and the response headers.

#### Scenario: RestTemplate notice
- **GIVEN** a `RestTemplate` with the adapter, an Omen rule (present → WARN) on `X-Api-Warn` and an instance listener
- **WHEN** `GET /v1/users/42` returns 200 with `X-Api-Warn: retiring`
- **THEN** the listener receives one notice with method `GET`, the full request URI including `/v1/users/42`, status 200 and values [`retiring`]

#### Scenario: RestClient notice
- **GIVEN** a `RestClient` with the adapter and the same rule
- **WHEN** `POST /v1/orders` returns 201 with `X-Api-Warn: retiring`
- **THEN** the listener receives one notice with method `POST` and status 201

#### Scenario: Error status evaluated, client behaviour kept
- **GIVEN** a `RestTemplate` with the adapter and default error handling
- **WHEN** the response is 404 with `X-Api-Warn: retiring`
- **THEN** a notice with status 404 is emitted, and the call fails with the same `HttpClientErrorException` it fails with without the adapter

### Requirement: WebClient evaluates every response
The Spring reactive adapter, registered as a filter on `WebClient`, SHALL evaluate every response exactly once per exchange with the Omen instance it was created with. It SHALL use the request method and URL, the response status code, and the response headers.

#### Scenario: WebClient notice
- **GIVEN** a `WebClient` with the adapter, an Omen rule (present → WARN) on `X-Api-Warn` and an instance listener
- **WHEN** `GET /v1/users/42` on the mock server returns 200 with `X-Api-Warn: retiring`
- **THEN** the listener receives one notice with method `GET`, the full request URI including `/v1/users/42`, status 200 and values [`retiring`]

#### Scenario: Each subscription is one exchange
- **GIVEN** the same client and an `always` rule
- **WHEN** the same request `Mono` is subscribed to twice
- **THEN** two requests reach the server and two notices are emitted

### Requirement: Header fidelity
Both adapters SHALL pass every response header to Omen, including every occurrence of a repeated header in the order received, without splitting, joining or altering values.

#### Scenario: Repeated header
- **GIVEN** a rule (equals `on` → WARN) on `X-Flag`
- **WHEN** the response carries `X-Flag: off` and `X-Flag: on`, through either adapter
- **THEN** a notice is emitted whose values are [`off`, `on`]

#### Scenario: Value with commas kept whole
- **GIVEN** the deprecation preset
- **WHEN** the response carries `Sunset: Sat, 31 Dec 2050 23:59:59 GMT` and `Deprecation: @1688169599`, through either adapter
- **THEN** a notice is emitted whose attributes report the sunset date 2050-12-31T23:59:59Z

### Requirement: Response passes through unchanged
Outside strict mode, both adapters SHALL hand on the same response object they received, without reading, buffering or consuming its body and without changing its status, headers or body.

#### Scenario: Same blocking response instance
- **GIVEN** a `RestTemplate` with a capturing interceptor before the adapter and another after it
- **WHEN** a response with a matching header passes through
- **THEN** both captured responses are the same instance

#### Scenario: Same reactive response instance
- **GIVEN** a `WebClient` with a capturing filter before the adapter and another after it
- **WHEN** a response with a matching header passes through
- **THEN** both captured responses are the same instance

#### Scenario: Body still readable
- **WHEN** a response with a matching header and a 1 MiB body passes through either adapter
- **THEN** the caller reads the full body, byte for byte identical to what the server sent

### Requirement: Request passes through unchanged
Both adapters SHALL forward the request unchanged, in every mode: same method, URI, headers and body.

#### Scenario: Blocking request identical
- **WHEN** a `RestClient` with the adapter sends `POST /v1/orders?expand=items` with headers and a JSON body
- **THEN** the mock server's expectations on method, URI, every header and the exact body all match, as they do for a client without the adapter

#### Scenario: Reactive request identical
- **WHEN** the same `POST` is sent by a `WebClient` with the adapter and by one without it
- **THEN** the mock server records the same method, path, headers and body for both

### Requirement: Call outcome unchanged outside strict mode
Outside strict mode, neither adapter SHALL throw or emit an error, and neither SHALL change whether a call succeeds or fails. Failures from the rest of the call SHALL propagate unchanged, and a failure inside Omen or the adapter SHALL be contained and logged at WARN at most once per adapter instance.

#### Scenario: Throwing listener
- **GIVEN** an instance listener that throws on every notice
- **WHEN** a response with a matching header passes through either adapter
- **THEN** the call completes normally with the response body

#### Scenario: I/O failure propagates as-is
- **WHEN** the server drops the connection after the request
- **THEN** each client fails with the same exception type it fails with without the adapter

#### Scenario: Internal failure contained
- **GIVEN** an adapter whose evaluation hits an unexpected runtime error
- **WHEN** two calls pass through it
- **THEN** both calls complete normally and exactly one WARN record is logged

### Requirement: Strict-mode failure in blocking clients
When Omen is in strict mode and evaluation fails, the blocking adapter SHALL close the response and throw Omen's strict-mode exception unchanged, so `RestTemplate` and `RestClient` calls fail with that exception and not with a wrapped one.

#### Scenario: RestTemplate fails with Omen's exception
- **GIVEN** Omen in strict mode with a rule (present → WARN) on `X-Api-Warn`
- **WHEN** a `RestTemplate` call receives `X-Api-Warn: retiring`
- **THEN** the call throws Omen's strict-mode exception, whose notices contain that WARN notice, and the response has been closed

#### Scenario: RestClient fails with Omen's exception
- **GIVEN** the same strict Omen instance
- **WHEN** a `RestClient` call receives `X-Api-Warn: retiring`
- **THEN** the call throws Omen's strict-mode exception, not a `RestClientException`

#### Scenario: Below minimum level passes
- **GIVEN** Omen in strict mode with the default minimum level WARN
- **WHEN** a response produces only an INFO notice
- **THEN** the call returns the body normally

### Requirement: Strict-mode failure in WebClient
When Omen is in strict mode and evaluation fails, the reactive adapter SHALL release the response body and signal Omen's strict-mode exception, unchanged, as the error of the response publisher. It SHALL NOT throw from the filter method itself.

#### Scenario: WebClient call errors
- **GIVEN** Omen in strict mode with a rule (present → WARN) on `X-Api-Warn`
- **WHEN** a `WebClient` call receives `X-Api-Warn: retiring`
- **THEN** the call's `Mono` terminates with Omen's strict-mode exception carrying the notice, and emits no value

#### Scenario: Client usable after failure
- **GIVEN** a strict `WebClient` whose previous call failed
- **WHEN** a further call receives a response without watched headers
- **THEN** the call completes with the response body

### Requirement: Client stacks are independent
The module SHALL NOT bring a Spring or Reactor dependency of its own. The blocking adapter SHALL work with only `spring-web` present, without `spring-webflux` or Reactor. The reactive adapter needs `spring-webflux`.

#### Scenario: RestTemplate without WebFlux
- **GIVEN** a class loader that hides `spring-webflux` and Reactor
- **WHEN** the blocking adapter class is loaded, linked and used to intercept a call
- **THEN** no class-loading error occurs
