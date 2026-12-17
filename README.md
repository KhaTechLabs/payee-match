# payee-match

Open-source Java library for payee name matching, for banks and fintechs building
Confirmation of Payee (UK) and, later, Verification of Payee (EU).

It compares the name a payer typed with the name on the account and returns `MATCH`,
`CLOSE_MATCH` or `NO_MATCH`, with a score and reason codes that explain the decision.
The engine is deterministic, thread-safe and has no runtime dependencies.

> **Status:** early development (`0.1.0-SNAPSHOT`), not yet published to Maven Central.
> The API may change. It has been tested on synthetic data only, so calibrate it on your own
> data before relying on it. It is not certified by any payment scheme.

## Build

Needs JDK 17 or later and Maven 3.8.1 or later.

```bash
mvn install
```

## Quick start

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-core</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-rules-uk</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

```java
import com.khatechlabs.payeematch.core.AccountType;
import com.khatechlabs.payeematch.core.MatchRequest;
import com.khatechlabs.payeematch.core.MatchResult;
import com.khatechlabs.payeematch.core.PayeeMatcher;
import com.khatechlabs.payeematch.core.RulePack;

PayeeMatcher matcher = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

MatchResult result =
    matcher.evaluate(MatchRequest.of("Bob Taylor", "Robert Taylor", AccountType.PERSONAL, "GB"));

result.outcome();     // CLOSE_MATCH
result.reasonCodes(); // [NICKNAME_MATCH]
result.matchedName(); // Optional[Robert Taylor]
```

By default the registered name is returned on a `CLOSE_MATCH`. Check that this is allowed for
you, or turn it off with a `DisclosurePolicy`.

## Your own rules

Extend the UK rules instead of copying them. Add a pack to your application that lists only your
differences, under `src/main/resources/payeematch/rules/acme-uk/`:

`pack.properties`

```properties
extends=uk
version=1
```

`nicknames.csv` (entries to add)

```
margaret,madge
```

`nicknames.remove.csv` (UK entries to drop)

```
robert,bert
```

Then load your pack in place of `uk`:

```java
PayeeMatcher matcher =
    PayeeMatcher.builder().rulePack(RulePack.classpath("acme-uk")).build();
```

See [adding and removing rules](docs/configuration.md#adding-and-removing-rules) for every file
that can be extended and the errors to expect.

## Documentation

- [Configuration guide](docs/configuration.md): thresholds, policies, disclosure, limits and rules
- [Outcomes and reason codes](docs/reason-codes.md)
- [UK Confirmation of Payee](docs/uk-confirmation-of-payee.md): responding to requests, writing a codec, modulus checking
- [Transport and message security](docs/security.md): mutual TLS, access tokens and message signatures
- [Logging and personal data](docs/logging-and-personal-data.md): what the library logs and keeps, and what you decide
- [Hosting a UK responder](docs/uk-responder.md): Spring Boot starter, direct and proxy modes, audit and metrics
- [Sending UK checks](docs/uk-requester.md): client, directory, retries, circuit breaker and caching
- [UK requirements and conformance](docs/uk-requirements-conformance.md): what the library does for UK CoP, where each behaviour comes from and how it is checked
- [Sandbox](docs/sandbox.md): local responder with test accounts, faults and throwaway keys
- [Testkit](payee-match-testkit/README.md): measure accuracy on your own labelled data
- [Accuracy report](docs/accuracy-report.md), [EU accuracy report](docs/accuracy-report-eu.md) and [performance report](docs/performance-report.md) for this release

## Modules

| Module | Contents | State |
|---|---|---|
| `payee-match-core` | Matching engine | Available |
| `payee-match-rules-uk` | UK honorifics, legal forms, nicknames and abbreviations | Available |
| `payee-match-testkit` | Synthetic data, accuracy metrics and gates | Available |
| `payee-match-protocol` | UK account checks, modulus checking, Confirmation of Payee answers, wire-format interface | Available |
| `payee-match-bom` | Version alignment | Available |
| `payee-match-bench` | Benchmarks (not published) | Development only |
| `payee-match-security` | Mutual TLS, OAuth tokens with signed client assertions, detached message signatures | Available |
| `payee-match-responder` | Answers UK Confirmation of Payee requests; no framework needed | Available |
| `payee-match-responder-spring-boot-starter` | Spring Boot starter that hosts the responder (optional) | Available |
| `payee-match-requester` | Client that sends UK Confirmation of Payee and EU Verification of Payee checks to other institutions | Available |
| `payee-match-sandbox` | Local UK and EU responder with test accounts and faults, JUnit extension, Docker image | Available |
| `examples/demo-bank` | [Reference Spring Boot app](examples/demo-bank/README.md) for a made-up bank that answers and sends checks (not published) | Example |

## Contributing and security

- [Contributing](CONTRIBUTING.md): what we can accept, the sign-off (DCO), building and testing
- [Security policy](SECURITY.md): report vulnerabilities privately, never in a public issue
- [Releasing](RELEASING.md): how versions are published to Maven Central

## Licence

[Apache License 2.0](LICENSE). See also [NOTICE](NOTICE).
