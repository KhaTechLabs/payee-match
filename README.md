# payee-match

[![CI](https://github.com/KhaTechLabs/payee-match/actions/workflows/ci.yml/badge.svg)](https://github.com/KhaTechLabs/payee-match/actions/workflows/ci.yml)
[![License](https://img.shields.io/github/license/KhaTechLabs/payee-match)](LICENSE)

Payee name matching for Java: UK Confirmation of Payee and EU Verification of Payee.

It compares the name a payer typed with the name on the account and returns `MATCH`,
`CLOSE_MATCH` or `NO_MATCH`, with a score and reason codes that explain the decision. The engine is
deterministic, thread-safe and has no runtime dependencies.

> **Status:** early development (`0.1.0-SNAPSHOT`), not yet on Maven Central. The API may change.
> Calibrate it on your own data before relying on it. It is not certified by any payment scheme.

## Quick look

```java
PayeeMatcher matcher = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

MatchResult result =
    matcher.evaluate(MatchRequest.of("Bob Taylor", "Robert Taylor", AccountType.PERSONAL, "GB"));

result.outcome();     // CLOSE_MATCH
result.reasonCodes(); // [NICKNAME_MATCH]
```

Dependencies, imports and your own rules are in [Getting started](docs/getting-started.md).

## Documentation

**Start here**
- [Getting started](docs/getting-started.md): dependencies, a first match, your own rules, building
- [Modules](docs/modules.md): what each artifact contains
- [Configuration guide](docs/configuration.md): thresholds, policies, disclosure, limits and rules
- [Outcomes and reason codes](docs/reason-codes.md)

**UK Confirmation of Payee**
- [UK Confirmation of Payee](docs/uk-confirmation-of-payee.md): codecs, account numbers, modulus checking
- [Hosting a UK responder](docs/uk-responder.md): Spring Boot starter, direct and proxy modes, audit and metrics
- [Sending UK checks](docs/uk-requester.md): client, directory, retries, circuit breaker and caching
- [UK requirements and conformance](docs/uk-requirements-conformance.md)

**EU Verification of Payee**
- [EU Verification of Payee](docs/eu-verification-of-payee.md): answering and sending requests, the EDS file, RVMs
- [EU requirements and conformance](docs/eu-requirements-conformance.md)

**Running it safely**
- [Transport and message security](docs/security.md): mutual TLS, access tokens and message signatures
- [Logging and personal data](docs/logging-and-personal-data.md)
- [Sandbox](docs/sandbox.md): local responder with test accounts, faults and throwaway keys
- [Demo bank](examples/demo-bank/README.md): reference Spring Boot application

**Measuring it**
- [Testkit](payee-match-testkit/README.md): measure accuracy on your own labelled data
- Reports: [UK accuracy](docs/accuracy-report.md), [EU accuracy](docs/accuracy-report-eu.md), [performance](docs/performance-report.md)

## Maintainer

Developed and maintained by [Kha Tech Labs](https://github.com/KhaTechLabs).

## Support

- Open a ticket in the [issue tracker](https://github.com/KhaTechLabs/payee-match/issues).
- Report a vulnerability privately, as set out in the [security policy](SECURITY.md).

## Project

- [Contributing](CONTRIBUTING.md): what we can accept, the sign-off (DCO), building and testing
- [Changelog](CHANGELOG.md)
- [Releasing](RELEASING.md): how versions are published to Maven Central
- [Apache License 2.0](LICENSE) and [NOTICE](NOTICE)
