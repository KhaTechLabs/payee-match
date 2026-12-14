# EU Verification of Payee: requirements and conformance

What the EPC scheme documents require of a participant, and what this library does about each
requirement. Written in December 2026 against the documents listed below and the code at commit
`6a576e8`. Each row gives the requirement, where it comes from, whether the library meets it and
what it does. Requirements marked **Bank** are the deploying bank's to meet; the library documents
them. The user guide is [eu-verification-of-payee.md](eu-verification-of-payee.md).

## Source documents

Published by the European Payments Council (europeanpaymentscouncil.eu); the documents are not
included here.

| Ref | Document | Version | Short name used below |
|---|---|---|---|
| RB | EPC218-23 VOP Scheme Rulebook | 1.1, issued 16 Mar 2026, effective 20 Sep 2026 | Rulebook |
| API | EPC103-24 VOP Inter-PSP API Specifications | 1.1.1, issued 4 May 2026, effective 20 Sep 2026 | API spec |
| MR | EPC288-23 Recommendations for the Matching Processes | 2.0, Nov 2026, Public (page footer still says DRAFT; the file is identical to the EPC download, checked on 2026-12-23) | Matching recs |
| ASF | EPC164-22 API Security Framework | 2.1, 16 Mar 2026 | Security framework |
| CS | EPC217-08 Best Practices, Extended Character Set, with the SEPA Conversion Table (.xls) | 1.1 | EPC217-08 |
| EDS-F | EPC057-25 EDS Local File Specifications | 1.4, 16 Jul 2026 | EDS file spec |
| EDS-A | EPC126-25 EDS API Specifications | 1.4 | EDS API spec |
| RVM | Agreement for routing and/or verification mechanisms | n/a | legal contract, no technical rules |

Not used (restricted or not available; none blocks the library): EPC305-24 Risk Management Annex (restricted to
participants; sets TLS versions and key lengths), the EPC cryptography recommendation referenced by
the Security framework, the ERPB "Guidance for VoP messages" (payer wording), ETSI TS 119 495 (PSD2
certificate profile).

## Design decisions

**D1. Character set: per-requester agreement list.** One set of BIC11 values per bank, empty by
default, configured by the bank (Spring Boot property and builder). It means "partners with whom we
have a bilateral or multilateral agreement to exchange characters beyond limited Latin" (API spec 3.1,
EPC217-08 section 5, Matching recs II).
- Responder: a request from a BIC not in the set whose name has any character outside the limited
  Latin set is rejected with 400 `FORMAT_ERROR`, pointer `/party/name`, before matching. A request from a
  BIC in the set is accepted as sent.
- Responder: the name returned with a close match is the held name as held for BICs in the set, and
  converted to limited Latin for everyone else. 
- Requester: the outgoing name is converted to limited Latin unless the responding BIC is in the
  requester's own set, which is empty by default.
- The BIC in the request is trustworthy only because the responder checks it against the number in the
  caller's certificate (API spec 2.4.2). The set must never be consulted before that check passes.
- Open point, not decidable from the documents: with a routing service (RVM) in the path, whose BIC
  appears in a request depends on the bank's arrangement with its RVM. The bank lists whichever BIC
  actually arrives. This is documented, not coded.

**D2. Matching: accept the EPC conversion as an equivalent spelling.** A name converted with the
EPC217-08 table (for example `Weiß` to `Weis`, `Æ` to `A`) is accepted as equal to the original, in
addition to today's spellings (`Weiss`, `Aegir`). Reason: a compliant sender converts with the table, and
v2.0 tells the responder to convert its stored name the same way before comparing. The table has a few
oddities (for example `Þ` to `b`, `ħ` to `i`); they are implemented as the table gives them, because
that is what other banks will send, and listed in the test data so they stay visible.

**D3. Name cache.** `VerifiedPairCache` belongs to the UK client only (`UkCopClient.Builder`), is off by
default, and the EU client has no cache. It stays opt-in and off by default, and the docs state that Rulebook 4.7 item 19 limits what a requesting PSP may keep from a response.


## Status key

- **Met**: the library does this, and a test or the code shows it.
- **Differs by design**: the library does something else on purpose, with the reason.
- **Not covered**: the library does not do it.
- **Bank**: the responsibility of the bank deploying the library; the library only documents it.

## A. Security and transport

| ID | Requirement | Source | Status | Action |
|---|---|---|---|---|
| A1 | Mutual TLS between participants | ASF 6; API 2.4.1 | Met (configuration) | Bank configures TLS; the responder starter requires client authentication in direct mode |
| A2 | Requester presents a PSD2 QWAC that includes the client-authentication usage | ASF Annex 3; API 2.4.1 | Met | The sandbox client certificate carries the client-authentication usage; `requireQwac` insists on the qualified statements |
| A3 | Responder presents an EV TLS certificate | ASF Annex 3 | Bank | Documented only |
| A4 | Responder checks that the BIC in the request and the number (NAN) in the caller's certificate are a pair in the directory | API 2.4.2; ASF 8.2.1 | Met (`EpcDirectory`, `CLIENT_INCONSISTENT`) | Tested; the check runs before the character agreements are read |
| A4a | Unknown or non-adherent caller: 401 `CLIENT_INVALID` | API 4.4.2 | Met | Tested through the engine |
| A5 | No message signing and no OAuth for VOP | ASF 9, 8.2 | Met (documented that way) | None |
| A6 | TLS version and key length as in the Risk Management Annex and the EPC cryptography recommendation | ASF 6 | Bank | Documented: these documents are restricted and the bank must apply them |
| A7 | Responder trust store holds all qualified root and intermediate CAs; client need not send the chain | ASF Annex 3 | Bank | Documented only |

## B. Message format

| ID | Requirement | Source | Status | Action |
|---|---|---|---|---|
| B1 | `POST /vop/v1/payee-verifications`, JSON, UTF-8 | API 4.1.1, 3.1 | Met | Tested |
| B2 | Headers `X-Request-ID` (UUID) and `X-Request-Timestamp`; response headers `X-Request-ID` and `X-Response-Timestamp` | API 4.1.2.1, 4.1.3.2 | Met | Tested |
| B3 | Timestamps ISO 8601, milliseconds, no trailing zeros, at least millisecond precision | API 4.2.9; RB AT-T056, AT-T061 | Met (`VopTimestamp`) | Tested |
| B4 | Text values: at least 1 character, within the stated maximum, not starting with whitespace | API 3.1 | Met (`EpcVopCodec.isText`) | None |
| B5 | Request body fields `party`, `partyAccount`, `partyAgent`, `requestingAgent`, optional `unstructuredRemittanceInformation` (one entry, max 140) | API 4.1.2.2 | Met | Tested |
| B6 | Name and identification code are mutually exclusive; exactly one identification form | API 4.4.2; RB 3.5.2 | Met (`VopCheck`, codec) | None |
| B7 | Unknown field: 400 `FORMAT_ERROR` | API 4.4.2 | Met | Tested |
| B8 | **BIC of the responding and requesting PSP is exactly 11 characters** | RB AT-C002, AT-D002; API 4.2.7 pattern `^[A-Z]{6}[A-Z0-9]{2}[A-Z0-9]{3}$` | Met | The codec rejects an 8-character BIC with 400 `FORMAT_ERROR` and the field pointer; the encoder writes the 11-character form |
| B9 | `partyNameMatch` is MTCH, CMTC, NMTC or NOAP; `partyIdMatch` is MTCH, NMTC or NOAP; `matchedName` is present if and only if CMTC | API 4.1.3.3, 4.2.5, 4.2.6; RB AT-R001, AT-R010, AT-R011 | Met | None |
| B10 | Error body `application/problem+json` with the codes `FORMAT_ERROR` and `TIMESTAMP_INVALID` (400), `CLIENT_INVALID` and `CLIENT_INCONSISTENT` (401), 500 | API 4.4 | Met | Tested for the 400 and 401 codes and for the 500 body: `application/problem+json`, `type` `about:blank`, title `Internal server error`, status 500, `X-Request-ID` echoed and `X-Response-Timestamp` set, and no detail, instance, cause or payee data in the body or the log (the test fails a lookup in the directory with a message holding a name and an IBAN). The API spec calls `code` mandatory in an error body but lists no code for a 500, so the body has none rather than an invented one |

## C. Timing and flow

| ID | Requirement | Source | Status | Action |
|---|---|---|---|---|
| C1 | Maximum 5 seconds from request to response, preferably 1 second or less | RB 3.3.2 B | Met: client deadline 5 s, attempt timeout 3 s | None |
| C2 | A response arriving after the reply to the requester is discarded | RB 3.3.2 | Met: the call returns at the deadline with `TIMEOUT` and a late answer is never delivered | Tested |
| C3 | No response within the time: tell the payer the check could not be done ("not possible") and that paying may send funds to an account not held by the payee | RB 3.3.2 B, PT-01.07R, 4.7 item 18 | Met | The Demo Bank texts carry the warning; tested |
| C4 | Responder available 24 hours a day, every day, apart from planned maintenance | RB 4.8 item 3 | Bank | Documented only |
| C5 | Responder validates syntax and gives a reason code if invalid or incomplete | RB 4.8 item 7 | Met (codec, 400 codes) | None |
| C6 | One inter-PSP request per IBAN; a bulk request from the payer becomes several | RB 3.2 | Met | `verifyAll` on the requester sends one request per IBAN, side by side, results in order, at most 1,000 per call |

## D. Responder behaviour

| ID | Requirement | Source | Status | Action |
|---|---|---|---|---|
| D1 | Answer with Match, No Match, Close Match with the name, or "not possible" | RB 3.2.1 | Met | None |
| D2 | Close match returns only the name that was in the request; never another holder's name | RB 1.3; MR III.2 | Met (the matcher returns the closest holder named by the payer) | Tested with a joint account |
| D3 | Identification code supported at directory level but not held for the payee: `NOAP`, HTTP 200 | API 4.2.6 note (i) | Met | None |
| D4 | Identification code type not supported at directory level: HTTP 400 | API 4.2.6 note (ii) | Met (`FORMAT_ERROR`) | None |
| D5 | Identification code is matched exactly; no close match | MR IV | Met | None |
| D6 | Natural persons can use only name plus IBAN, not an identification code | API 4.2.1 note | Met | An identification check on a natural person's account answers `NOAP` |
| D7 | Only process and store request data to answer it and for disputes | RB 4.8 item 17 | Met in the library and in Demo Bank | Library logs print only exception class names and records hold no names. Demo Bank was audited on 2026-12-22: it has no database and writes no files, its ledgers are in memory, and metrics are tagged by status, outcome and reason only. A test sends names, IBANs, account numbers and an LEI through every path (UK and EU, answering and sending, good and malformed requests) with debug logging on and checks no log line holds them. It found that Spring MVC's debug log printed the request form through its `toString`; the forms, the answer view and the ledger accounts now print no values. A bank's own stores are its own to audit; see [Logging and personal data](logging-and-personal-data.md), which also notes that the EPC security framework recommends a payload audit trail that the library's own audit records do not hold |

## E. Requester behaviour

| ID | Requirement | Source | Status | Action |
|---|---|---|---|---|
| E1 | Find the responding bank's endpoint from the directory, and check the directory lists the requested identification code type before sending | RB 3.2; ASF 8.3 | Met | See H1 to H5 |
| E2 | Report the response unaltered to the payer; inform of any result that is not Match; warn on No Match, "not possible" or no answer | RB 3.4 PT-01.07 | Met | Demo Bank texts; tested |
| E3 | Store only what is needed to answer the payer and for disputes | RB 4.7 item 19 | Met for EU (no cache). The UK `VerifiedPairCache` stays opt-in | Docs wording (D3) |
| E4 | Send names in limited Latin unless an agreement says otherwise | API 3.1; MR II | Met | Outgoing names are converted to basic Latin unless the responding PSP is in the requester's character agreements |

## F. Character set

| ID | Requirement | Source | Status | Action |
|---|---|---|---|---|
| F1 | The set every PSP must accept is a to z, A to Z, 0 to 9, `/ - ? : ( ) . , ' +` and space | API 3.1; CS 3 | Met (`SepaCharacters` is identical) | None |
| F2 | Unless agreed otherwise, only limited Latin is exchanged. A request outside it without an agreement is rejected, not processed | API 3.1; MR II | Met | A request with other characters from a PSP without an agreement is refused with 400 `FORMAT_ERROR` at `/party/name`, before matching |
| F3 | Responder converts the name it holds to limited Latin before comparing | MR II | Met (different method) | Accents are folded on both sides, which gives the same result for ordinary names; the table forms are accepted as well (G3) |
| F4 | A close-match name goes out in limited Latin unless agreed | MR II; API 4.1.3.3 ("in the relevant character set") | Met | A close-match name goes out in basic Latin unless the requester is in the responder's character agreements |
| F5 | Conversion of the characters JSON adds: `"` `<` `>` `@` become `.`; `&` becomes `+`; `_` becomes `-` | API 3.1 table | Met | `SepaCharacters.convert` handles them |
| F6 | Conversion of all other characters follows the EPC217-08 table | API 3.1; CS 6.1 | Met | The conversion table is a resource and a test checks every row (`SepaConversionTableTest`). A character the table does not list keeps the older handling (curly quotes to `'`, dashes to `-`, letters transliterated, otherwise a space) |
| F7 | `Ŧ` and `ŧ` become `T` and `t` | CS table row U+0166, U+0167 | Met | `Ŧ` and `ŧ` read as `T` and `t` in matching |
| F8 | The extended characters in names are allowed by agreement between PSPs | API 3.1; CS 5 | See D1 |  |
| F9 | Reference and identifier fields: limited Latin only, no leading or trailing `/`, no `//` | CS 6.3 | Met | Identification codes must be basic Latin, with no leading or trailing `/` and no `//`: 400 `FORMAT_ERROR` |
| F10 | A response that is not in limited Latin, from a PSP without an agreement, is rejected and not used | MR II (Sending a VOP Response); API 3.1 | Met | Found when v2.0 was read again on 2026-12-22. `EpcVopClient` refuses such a close-match name with `INVALID_RESPONSE`, unless the payee's PSP is in `characterAgreements` |

## G. Matching (Matching recs v2.0)

| ID | Requirement | Source | Status | Action |
|---|---|---|---|---|
| G1 | Match for a person: exact first and last name of at least one and the same holder | MR III.1 a | Met | Tested |
| G2 | Clean-up before matching: ignore case; convert to limited Latin; remove non-alphabetic punctuation except digits; remove honorifics; trim spaces | MR III.0 | Met | Tested (`EpcMatchingRecommendationsTest`) |
| G3 | **A name converted with the EPC table matches the original** (`Weis` and `Weiß`) | MR II; CS table | Met | `Hans Weis` against `Hans Weiß` is a Match. Switched by `MatchConfig.sepaConversionEquivalent` (off by default, on in `epcRecommendations()`, so the UK is untouched); `SepaConversionMatchingTest` runs every Latin letter of the table. `ĳ`, `Ĳ`, `Ŀ` and `ŀ` are handled. Not covered: Greek or Cyrillic letters inside a Latin word, which stay a mismatch on purpose |
| G4 | Legal persons: a commercial name can match when the bank holds reliable commercial names | MR III.1 b | Met (`tradingNames`) | None |
| G5 | Close match scenarios for persons: spelling distance, two letters swapped, initial plus surname, phonetic replacement | MR III.2 | Met | Tested. Sound-alike words (`Stefan`, `Stephan`) are a close match with `PHONETIC_MATCH` (`MatchConfig.phoneticMatch`, on in the EPC preset) |
| G6 | Close match scenarios for companies: spelling distance, two letters swapped, words in another order, common abbreviations, phonetic replacement | MR III.2 | Met | Tested. A sound-alike word counts only when both names carry the same legal form. An abbreviation (`Intl` for `International`, `Gebr.` for `Gebrüder`) is a Close Match with `ABBREVIATION_EXPANDED`, as the recommendations list it (`MatchConfig.abbreviationIsCloseMatch`, on in the EPC preset only) |
| G7 | The responder may apply stricter or looser criteria and is liable for its answer | MR I, III, VI | Met (configurable) | None |
| G8 | Leading or trailing spaces received are trimmed before matching | MR III.0 | Differs by design | The codec rejects a leading space with 400, which the API spec requires ("values shall not start with whitespace"). The API spec governs |

## H. Directory (EDS)

| ID | Requirement | Source | Status | Action |
|---|---|---|---|---|
| H1 | The directory stores the **full endpoint address** (for example `https://vopxxx.bankbic.com/vop/v1/payee-verifications`) and the client uses it as it is | EDS-A 4.5 example; EDS-F `apiUri` | Met | The client uses the stored address as given; the `gateway` address is a full address too |
| H2 | One participant (an RVM or a bank) can host the API for many account-holding banks: `participantBic` and `accountHoldingBic` are separate | EDS-F 6.1 | Met | `accountHoldingBics`; the directory finds a participant by either BIC |
| H3 | Records carry environment (L or T), operation, API version, priority number (primary and backup), validity start and end | EDS-F 6.1 | Met | `VopEndpoint`: the requester picks the chosen environment, current version and validity, tries priority 1 first and moves to the backup after a failed attempt |
| H4 | Supported identification codes are options (`VERLEI`, `VERBIC`, `VC...`, `VCPROP`) with a readiness date and optional leaving date | EDS-F 9.2 | Met | `options` with `OptionPeriod`; a code is supported only inside its dates |
| H5 | Roles: `REQUES` and `RESPON`; up to 5 NANs per participant; readiness and leaving dates | EDS-F 6.1, 9.1 | Met | `VopRole`, readiness and leaving dates; an entry with no roles means both |
| H6 | The directory holds no IBANs. The IBAN-to-BIC lookup is a separate source | EDS-F 2.1 | Met (`IbanBicResolver`) | None |
| H7 | A bank gets the directory by download or API and keeps a local copy | EDS-A 3, 4 | Partly met | `EdsFileLoader` reads the downloaded XML, JSON or CSV file into the directory; the library does not download it. The CSV delimiter and quoting are not in the specification and follow the EPC example spreadsheet and the API description; the EPC example XML, JSON and spreadsheet (as CSV) all load to the same participants, a real CSV download has not been tried |

## I. Not covered by the library

Adherence and registration (RB 4.4, 4.5, RB Annex I, EPC071-25), liability and indemnity (RB 4.9),
reporting incidents to the EPC (RB 4.7, 4.8), agreements with RVMs (RB 4.7 items 24, 25; 4.8 items 12,
13), terms and conditions with payers and know-your-customer (RB 4.7, 4.8), fees (RB 5.4). The user
guide lists these so that a bank does not assume the library covers them.

