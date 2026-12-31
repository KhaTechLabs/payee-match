# UK Confirmation of Payee: requirements and conformance

What this library does for UK Confirmation of Payee (CoP), where each behaviour comes from, and how
it is checked.

**Read this first.** The CoP rules, standards and API specification are issued to scheme
participants by Pay.UK and are not public. This project has not read them and cannot show that the
library conforms to them. This table is therefore not a conformance statement against the scheme.
It separates what is checked against a public document, what is this project's own design, and what
only a participant can check. Where a row says "Check with your scheme documents", do that before you
go live.

## Sources

| Code | Source | Public | Used for |
|---|---|---|---|
| V | Vocalink, "Validating account numbers: UK modulus checking", versions 9.00 and 9.20 (v9.20 valid from 5 December 2026), with the `valacdos.txt` and `scsubtab.txt` tables | Yes | Modulus checking, account number conversions |
| W | Weavr's public "Confirmation of Payee reason codes" pages and its "Confirmation of Payee Guide for Embedders" v1; other providers' public documentation | Yes, a third party's description | Reason codes and what each means |
| P | Pay.UK's public CoP FAQ | Yes | A close match returns the account name |
| S | Pay.UK's CoP rules, standards and API specification | **No, issued to participants** | Not read |
| D | This project's design | | Everything else |

The full list of where the protocol module's knowledge comes from is in its
[provenance](../payee-match-protocol/PROVENANCE.md).

Status: **Met** (checked against a public source or fully by tests), **Design** (this project's
choice, not taken from the scheme), **Check** (depends on S; check with your scheme documents),
**Bank** (yours to do).

## A. Messages and security

| ID | Behaviour | Basis | Status | Notes |
|---|---|---|---|---|
| A1 | The library defines no wire format. You write a `SchemeCodec` from the specification you receive | S | Bank | `UkCopResponderTest` and the sandbox use a test codec; nothing here is derived from S |
| A2 | Building blocks for mutual TLS, OAuth client-credentials tokens and detached JWS signatures over the exact body bytes | D | Check | Which of them a scheme requires, and the header names, claims and certificate profile, come from S, so they are settings, not built in. Tested end to end with the sandbox (`DemoBankTest`, `UkCopClientTest`) |
| A3 | Responder status codes: 200, 400, 401, 403, 413, 429, 500, 503 | D | Check | Documented in [Hosting a UK responder](uk-responder.md). Map them in a gateway if S says otherwise |
| A4 | No default security mode: startup fails until you choose `direct` or `proxy` | D | Met | `AutoConfigurationTest` |

## B. Answers

| ID | Behaviour | Basis | Status | Notes |
|---|---|---|---|---|
| B1 | Sort code not served `SCNS`; no account or closed `AC01`; secondary reference `IVCR`; opted out `OPTO`; switched `CASS`; not supported `ACNS`; name does not match `ANNM` | W | Check | Code names and what each means are taken from public provider documentation. Tested in `UkCopResponderTest` |
| B2 | Name matches but the account type differs: `CLOSE_MATCH` with `BANM` (the account is business) or `PANM` (personal), no name returned | W | Check | Public sources describe `BANM` and `BAMM` in different words. The library follows Weavr's guide. Check the exact meaning against S |
| B3 | Name close: `MBAM`, with the name; close and the other account type: `BAMM` or `PAMM`, with the name | W, P | Check | A close match returns the account name by default, as the public FAQ says. A `DisclosurePolicy` can withhold it; do that only if your scheme rules allow it |
| B4 | A closed account is answered `AC01`, as if it did not exist | D | Design | The public code list has no code for a closed account. Change the status your lookup returns if the scheme says otherwise |
| B5 | Account type counts as different only when both the payer's choice and your record are known | D | Design | `unknownTypeOnEitherSideIsNotAMismatch` |
| B6 | A name over the limit is a 400 problem whose message never contains the name | D | Met | `oversizeNameIsABadRequestWithoutTheName` |
| B7 | An unexpected failure is a 500 with no cause or payee data in the body or the log | D | Met | `ResponderEngineTest` (a failing lookup, a null lookup); the Demo Bank log test |

## C. Matching

| ID | Behaviour | Basis | Status | Notes |
|---|---|---|---|---|
| C1 | `MATCH` at a score of 0.92 or more, `CLOSE_MATCH` at 0.78 or more; otherwise `NO_MATCH` | D | Bank | These are conservative starting points, not scheme-mandated values. Your institution owns them. See the [configuration guide](configuration.md) |
| C2 | A clean `MATCH` is kept for names that are the same after trivial normalisation. An initial, a nickname, a typo or a word order change is at most a `CLOSE_MATCH` | D | Design | [Reason codes](reason-codes.md) lists every cap |
| C3 | A lookalike character (capital `I` for `l`, a zero for `o`, Cyrillic or Greek letters in a Latin word) is `NO_MATCH` | D | Met | `HOMOGLYPH_PENALTY`. All 7,532 Companies House spoofs (23 December 2026 snapshot) and every golden spoof return `NO_MATCH` |
| C4 | Joint holders, trading names and honorifics are handled; a trading name or one joint holder can be a `MATCH` or capped at `CLOSE_MATCH` by setting | D | Design | `MatchConfig` |
| C5 | The UK answers are pinned by a snapshot of the golden and synthetic pairs, so a change for another scheme cannot alter one quietly | D | Met | `UkOutcomeSnapshotTest`, 20,098 pairs. The last change was deliberate: with an unknown account type, a middle word that only one name has is at most a close match (170 answers, all for `UNKNOWN`). Before that, rule pack `uk@0.2.0` added short forms and six cases, and two spellings of Mohammed now report `NICKNAME_MATCH` instead of a typo, with the same outcome. Before that, seven cases for split and joined names were added, and no earlier answer changed. Before that, `St` as `Saint`, `1st` as `first` and `Siobhan`/`Shivaun` as one name (6 pairs) |
| C6 | Measured accuracy: the UK golden set (98 pairs, no known gaps left), 20,000 synthetic pairs and 97,793 pairs made from 50,000 real company names | D | Met, with limits | See the [accuracy report](accuracy-report.md). There is no public list of real personal-name pairs and no real outcomes, so the personal-name figures come from made-up names |

## D. Account numbers and modulus checking

| ID | Behaviour | Basis | Status | Notes |
|---|---|---|---|---|
| D1 | The modulus algorithm and its exceptions 1 to 14 follow Vocalink's specification | V | Met | All 34 test cases of chapter 3.1 of v9.20 pass against Vocalink's published tables (run on 2026-12-23). The test is skipped in a normal build, because the tables are Vocalink's and are not shipped; see [how to run it](uk-confirmation-of-payee.md#modulus-checking) |
| D2 | Account numbers of other lengths are converted to eight digits as the specification describes | V | Met | `UkIdentifiersTest` |
| D3 | A sort code with no rule is `NOT_CHECKABLE`, to be treated as valid | V | Met | `ModulusCheckerTest` |
| D4 | The tables change several times a year | V | Bank | Load them once, share the checker, and reload it when Vocalink publishes new ones |
| D5 | A passing modulus check shows a plausible account number, not that the account exists | V | Met | Said in the guide |

## E. Requester behaviour

| ID | Behaviour | Basis | Status | Notes |
|---|---|---|---|---|
| E1 | 3 s for one attempt, 5 s for the whole check, at most 2 attempts, a backoff of 100 ms that doubles with jitter | D | Check | These are this project's defaults. Pay.UK's service levels are in S |
| E2 | Retries of connection failures, timeouts, 500, 502, 503, 504 and 429 (after `Retry-After` when it fits); 401 or 403 once with a new token; other 4xx are not retried | D | Check | `UkCopClientTest`. The same interaction id goes with every attempt of one check, with a fresh signature |
| E3 | A circuit breaker pauses a participant after 5 failures in a row for 30 s | D | Design | |
| E4 | A check that gets no answer is `NOT_POSSIBLE` with the reason, never an exception and never a pass | D | Met | `UkCopClientTest` |
| E5 | A bad or missing signature on an answer is refused (`INVALID_SIGNATURE`); a body over 64 KiB is refused | D | Met | |
| E6 | The verified-pair cache is off by default; it keys on a keyed hash and by default keeps only `MATCH` answers | D | Bank | A cached answer can hold a name, so it is personal data. Check that reusing answers fits your scheme rules before you turn it on |
| E7 | `verifyBatch` checks many names with a limit on how many run at once | D | Design | |

## F. Data protection and logs

| ID | Behaviour | Basis | Status | Notes |
|---|---|---|---|---|
| F1 | The library logs no name, account number or message body | D | Met | `DemoBankTest.noNameIbanOrAccountReachesALogLine` sends payee data through every UK and EU path with debug logging on and checks every log line |
| F2 | Audit records and metrics hold no name; the account is a keyed hash when `audit.identifier-key` is set | D | Met | `CheckRecord` |
| F3 | What your own code logs and keeps is yours to decide | | Bank | [Logging and personal data](logging-and-personal-data.md) |

## What cannot be checked from public material

- Whether the reason codes, their names and their exact meanings match Pay.UK's list (B1 to B3).
- The message format, headers, security profile and service levels of the scheme (A1 to A3, E1, E2).
- How the scheme wants a closed account, an opted-out account or a switched account answered (B4).
- Real-world accuracy on personal names and on real payments (C6).

If you are a participant, you can close these by checking the rows marked **Check** against the
documents Pay.UK gave you. Tell us where the library differs.
