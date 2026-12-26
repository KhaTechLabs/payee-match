# Getting started

From nothing to a first match, and how to add your own rules.

## Quick start

In every snippet, `VERSION` is the release you use: take the latest from
[Maven Central](https://central.sonatype.com/namespace/com.khatechlabs) and pin it. See the
[changelog](../CHANGELOG.md) before you upgrade.

The UK and EU rule packs are inside `payee-match-core`, so one dependency is enough to start.

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-core</artifactId>
  <version>VERSION</version>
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

See [adding and removing rules](configuration.md#adding-and-removing-rules) for every file
that can be extended and the errors to expect.

## Logging

The requester, the responder and the EDS directory loader log through [SLF4J](https://www.slf4j.org/),
so the lines go to whichever logger your application already uses (Logback, Log4j2, or `java.util.logging`
through an SLF4J binding). Spring Boot applications need nothing. The matching engine in
`payee-match-core` does not log. Messages contain BICs, participant ids and exception class names, never
payee names or account numbers. If no SLF4J binding is on the classpath, SLF4J prints one warning at
start-up and the library's log lines are dropped.

## Build from source

Needs JDK 17 or later and Maven 3.8.1 or later.

```bash
mvn install
```

Next: [Configuration guide](configuration.md), [Outcomes and reason codes](reason-codes.md), [Modules](modules.md).
