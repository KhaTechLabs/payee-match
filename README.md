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
  <groupId>com.khalabs</groupId>
  <artifactId>payee-match-core</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
<dependency>
  <groupId>com.khalabs</groupId>
  <artifactId>payee-match-rules-uk</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

```java
import com.khalabs.payeematch.core.AccountType;
import com.khalabs.payeematch.core.MatchRequest;
import com.khalabs.payeematch.core.MatchResult;
import com.khalabs.payeematch.core.PayeeMatcher;
import com.khalabs.payeematch.core.RulePack;

PayeeMatcher matcher = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();

MatchResult result =
    matcher.evaluate(MatchRequest.of("Bob Taylor", "Robert Taylor", AccountType.PERSONAL, "GB"));

result.outcome();     // CLOSE_MATCH
result.reasonCodes(); // [NICKNAME_MATCH]
result.matchedName(); // Optional[Robert Taylor]
```

By default the registered name is returned on a `CLOSE_MATCH`. Check that this is allowed for
you, or turn it off with a `DisclosurePolicy`.

## Documentation

- [Configuration guide](docs/configuration.md): thresholds, policies, disclosure and limits
- [Outcomes and reason codes](docs/reason-codes.md)
- [Testkit](payee-match-testkit/README.md): measure accuracy on your own labelled data

## Modules

| Module | Contents | State |
|---|---|---|
| `payee-match-core` | Matching engine | Available |
| `payee-match-rules-uk` | UK honorifics, legal forms, nicknames and abbreviations | Available |
| `payee-match-testkit` | Synthetic data, accuracy metrics and gates | Available |
| `payee-match-bom` | Version alignment | Available |
| `payee-match-bench` | Benchmarks (not published) | Development only |
| `payee-match-protocol`, `-security`, `-requester`, `-responder`, `-sandbox` | Scheme integration | Planned, no code yet |

## Licence

[Apache License 2.0](LICENSE)
