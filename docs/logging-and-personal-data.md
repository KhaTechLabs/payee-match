# Logging and personal data

A payee check carries personal data: the payee's name, an account number or IBAN, and for a close
match the name the payee's bank holds. What your application writes to its logs and stores is your
decision and your responsibility. This page says what the library does and where you need to take
care.

## What the library does

- **It does not log payee data.** Log lines of the library print exception class names, BICs, request
  ids and timings, never a name, an IBAN, an account number or a LEI. Error details never quote a
  request body.
- **Its audit records and metrics hold none.** `CheckRecord` (what a `ResponderListener` receives)
  has the client, the outcome, the reason code and the time. Metrics are tagged by status, outcome
  and reason only. With `payeematch.responder.audit.identifier-key` set, a record carries a keyed
  hash of the account, never the account.
- **Some of its types print payee data if you print them.** These are Java records, and a record's
  `toString` shows every field:

  | Type | Shows |
  |---|---|
  | `PayeeCheckRequest`, `UkAccount` | sort code, account number, name |
  | `MatchRequest` | submitted and registered names, trading names, joint holders |
  | `MatchResult` | the registered name returned on a close match |
  | `RegisteredAccount` | holder name, trading names, joint holders |
  | `PayeeCheckResponse` | the account name returned on a close match |
  | `VopWire.Party`, `VopWire.PartyAccount`, `VopWire.Response` | name, IBAN, matched name |

  `VopCheck`, `EuPayeeCheck`, `VopAnswer`, `VerificationResult` and `EuVerificationResult` leave the
  name out of `toString` (the IBAN is masked).

## What you decide

The library leaves it to you what to print and what to keep:

- **Do not pass the types above to a logger by accident**, for example `log.debug("check {}", request)`.
  The same goes for a Spring controller that takes one of them as a `@RequestBody`: with debug
  logging on for Spring MVC, Spring prints the body it read through `toString`. Demo Bank hit this
  with its own form records; it now prints no values, and a test checks every log line of every
  path (see `DemoBankTest`).
- **Keep what you need, deliberately.** The EPC API Security Framework (EPC164-22, section 12)
  strongly recommends an audit trail that includes request and response payloads, kept for at least
  six months. The Rulebook (EPC218-23, section 4.7 item 19 and 4.8 item 17) allows a PSP to process
  and store the information of a request only to answer it and for dispute resolution. An audit trail
  for disputes can therefore hold payloads. The library's own audit records do not, so if you want
  that, add it in a `ResponderListener` or around the client, and treat it as personal data:
  protect it against tampering, limit who can read it, and delete it when the time you need it is
  over.
- **Debug logs are not an audit trail.** They are rarely integrity-protected or access-controlled and
  often copied to other systems. Keep payee data out of them unless you have a reason.
- **Caches and stores.** The UK verified-pair cache can hold the registered name a bank returned; see
  [Sending UK checks](uk-requester.md#verified-pair-cache). The EU client keeps no cache of answers.

This is a description of the library, not legal advice. Which rules apply to you (UK GDPR or GDPR, the
scheme rules of Pay.UK or the EPC, your regulator) and what they ask of your logs and records is for
you and your data protection officer to decide.
