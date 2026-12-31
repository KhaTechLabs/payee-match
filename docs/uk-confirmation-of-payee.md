# UK Confirmation of Payee

These classes are published inside `payee-match-responder` and `payee-match-requester`, not as an artifact of their own. They hold what a UK Confirmation of Payee (CoP) participant needs around the
matching engine: account identifiers, modulus checking, the mapping from a match to a CoP answer,
and an interface for the wire format.

The CoP API specification is issued by Pay.UK to participants and is not public. This project does
not contain it, and nothing here is derived from it. You connect the library to your copy of the
specification by implementing one interface, `SchemeCodec`.

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-responder</artifactId>
  <version>VERSION</version>
</dependency>
```

The classes depend only on `payee-match-core`. They have no JSON library: use your own, or the one
your framework provides.

## Sending a request (requester)

To check a payee with another institution, use the [requester client](uk-requester.md). It finds
the institution for the sort code, sends the signed request, checks the signed answer, and retries
or reports "not possible" when there is no answer.

## Answering a request (responder)

On Spring Boot, the [responder starter](uk-responder.md) wraps all of this in an HTTP endpoint,
including security, time limits and audit. The rest of this section shows the building blocks it
uses.

```java
PayeeMatcher matcher = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();
UkCopResponder responder = new UkCopResponder(matcher);

PayeeCheckRequest request = codec.decodeRequest(incomingMessage);
UkAccount account = (UkAccount) request.account();

AccountLookup lookup = yourLedger.find(account)                  // your account lookup
    .map(a -> AccountLookup.found(new RegisteredAccount(
        a.legalName(), a.type(), a.status(), a.tradingNames(), a.jointHolders())))
    .orElse(AccountLookup.notFound());

PayeeCheckResponse response = responder.respond(request, lookup);
return codec.encodeResponse(response);
```

`AccountLookup` also has `secondaryReferenceNotFound()` and `sortCodeNotServed()`.

### How an answer is built

| Situation | Outcome | Reason code | Name returned |
|---|---|---|---|
| Sort code not served | `NO_MATCH` | `SCNS` | no |
| No such account, or `CLOSED` | `NO_MATCH` | `AC01` | no |
| Secondary reference not found | `NO_MATCH` | `IVCR` | no |
| `OPTED_OUT` | `NO_MATCH` | `OPTO` | no |
| `SWITCHED` | `NO_MATCH` | `CASS` | no |
| `NOT_SUPPORTED` | `NO_MATCH` | `ACNS` | no |
| Name matches, same account type | `MATCH` | none | no |
| Name matches, other account type | `CLOSE_MATCH` | `BANM` (account is business) or `PANM` (account is personal) | no |
| Name close, same account type | `CLOSE_MATCH` | `MBAM` | if allowed |
| Name close, other account type | `CLOSE_MATCH` | `BAMM` or `PAMM` | if allowed |
| Name does not match | `NO_MATCH` | `ANNM` | no |

- **Account type** counts as different only when both the payer's choice and your record are
  known. If you do not record the type, use `AccountType.UNKNOWN`, which matches more
  cautiously (see [Account types](configuration.md#account-types)).
- **Name disclosure** follows the matcher's `DisclosurePolicy` (see the
  [configuration guide](configuration.md)). Public CoP material says the payer is shown the actual
  account name on a close match, so for UK CoP keep the default, which returns it with `MBAM`,
  `BAMM` and `PAMM`. A policy that withholds the name makes those answers depart from what the
  scheme expects; use it only if your scheme rules allow that.
- **Closed accounts** are answered like accounts that do not exist (`AC01`), which tells the payer
  not to continue. The public CoP code list has no separate code for a closed account, so this is
  this library's choice; if your scheme rules say otherwise, change the status your lookup
  returns.
- **Oversize names** throw `SchemeException` with a 400 problem. Its message never contains the
  name.

Check this mapping against the scheme rules you receive from Pay.UK. The [UK requirements and conformance table](uk-requirements-conformance.md) lists what is checked against public documents and what only a participant can check. The reason codes are taken
from public participant documentation; see [provenance](../payee-match-protocol/PROVENANCE.md).

## Writing a `SchemeCodec`

Generate your request and response classes from the specification Pay.UK gives you, then convert
them:

```java
public final class MyCopCodec implements SchemeCodec<MyCopRequest, MyCopResponse> {

  @Override
  public PayeeCheckRequest decodeRequest(MyCopRequest m) {
    try {
      UkAccount account = new UkAccount(
          SortCode.parse(m.getSortCode()), m.getAccountNumber(),
          Optional.ofNullable(m.getSecondaryReference()));
      return new PayeeCheckRequest(account, m.getName(), toAccountType(m.getAccountType()));
    } catch (IllegalArgumentException e) {
      // The message names the field, never the payee.
      throw new SchemeException(Problem.of(400, "Invalid request", e.getMessage()));
    }
  }

  @Override
  public MyCopResponse encodeResponse(PayeeCheckResponse r) {
    MyCopResponse out = new MyCopResponse();
    out.setMatched(r.outcome() == CheckOutcome.MATCH);
    r.reasonCode().ifPresent(out::setReason);
    r.accountName().ifPresent(out::setName);
    return out;
  }

  // encodeRequest and decodeResponse do the reverse, for the requesting side.
}
```

The field names above are placeholders; use the ones in your specification. A codec must be
thread-safe and must never log names.

## Account numbers

`UkAccount` needs an eight-digit account number. Convert other lengths first:

```java
UkAccountNumbers.standardise("123456", null);                                   // "00123456"
UkAccountNumbers.standardise("0123456789", LongNumberRule.LAST_EIGHT);          // "23456789"
UkAccountNumbers.standardiseWithSortCode(sortCode, "123456789",
    LongNumberRule.MOVE_FIRST_DIGIT_TO_SORT_CODE);                              // changes the sort code
```

Which rule a nine or ten digit number needs depends on the institution. Vocalink's modulus checking
specification lists them.

## Modulus checking

A modulus check catches a mistyped account number before a name check or payment is sent. It is
mainly useful on the requesting side; it does not show that an account exists.

The weight tables belong to Vocalink and change several times a year, so they are not part of this
library. Download `valacdos.txt` and `scsubtab.txt` from Vocalink's modulus checking page and load
them:

```java
ModulusChecker checker = ModulusChecker.load(Path.of("valacdos.txt"), Path.of("scsubtab.txt"));

switch (checker.check(account)) {
  case VALID -> { }          // possible at this sort code
  case INVALID -> { }        // ask the payer to check the account number
  case NOT_CHECKABLE -> { }  // no rule for this sort code: treat as valid
}
```

Load the files once and share the checker; it is immutable and thread-safe. Reload it when Vocalink
publishes new tables.

To check the implementation against Vocalink's own test cases with your copy of the files:

```bash
mvn -pl payee-match-protocol -am test \
    -Dpayeematch.modulus.weights=/path/valacdos.txt \
    -Dpayeematch.modulus.substitutions=/path/scsubtab.txt
```

The specification's chapter 3.1 lists 34 test cases and the test runs all of them. On 2026-12-23 all
34 passed against specification v9.20 with `valacdos.txt` valid from 5 December 2026 and
`scsubtab.txt` valid from 13 June 2005, as published on Vocalink's page. Without the files the test is
skipped, so an ordinary build does not run it.


## What you need to arrange from Pay.UK

The Confirmation of Payee rules and the API specification are available only to Pay.UK participants,
so the library does not include them and the project cannot obtain them for you. You arrange them
through your own Pay.UK membership:

- **The CoP rules and the API specification.** Check the rows marked "Check" in
  [the conformance table](uk-requirements-conformance.md) against your copies. The library follows
  the public material and cannot settle those rows itself.
- **Your own data.** The accuracy figures use Companies House and synthetic names. Measure the
  matching on your own payee names and outcomes before you rely on the thresholds.
- **Modulus tables.** Download `valacdos.txt` and `scsubtab.txt` from Vocalink (see
  [Modulus checking](#modulus-checking)); they are not shipped.
