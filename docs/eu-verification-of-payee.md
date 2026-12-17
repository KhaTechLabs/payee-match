# EU Verification of Payee

`payee-match-protocol` contains, in the package `com.khatechlabs.payeematch.protocol.eu`, what a
participant in the EPC Verification Of Payee (VOP) scheme needs around the matching engine: the
messages of the inter-PSP API, their validation, IBAN, BIC and LEI checks, and the mapping from a
match to a VOP answer. The EU rule pack, `payee-match-rules-eu`, supplies the names data.

Unlike the UK scheme, the EPC publishes its API specification. The code follows the *Verification
Of Payee Inter-PSP API Specifications* (EPC103-24 v1.1.1, effective 20 September 2026), the
*Verification Of Payee Scheme Rulebook* (EPC218-23) and the *EPC Recommendations for the Matching
Processes under the VOP Scheme Rulebook* (EPC288-23, version 2.0). Check them against the versions
in force for you.

**Status of the documents.** The Rulebook (v1.1) and the API specification (v1.1.1) take effect on
20 September 2026. The matching recommendations (EPC288-23 v2.0, November 2026, distribution Public)
are guidance and do not form part of the Rulebook; the copy this library was checked against is the one
the EPC publishes, though its page footer still carries the word DRAFT from the file name. The library follows all of
them (see [the requirements and conformance table](eu-requirements-conformance.md), which lists
each requirement and what the library does about it); where they leave a choice to the responding PSP, the choice is a setting, not a fixed rule.

Under v2.0, requests and responses carry only the limited Latin character set unless the two PSPs
have an agreement that says otherwise. What the library does about that:

- A request from a PSP you have no character agreement with, whose name has characters outside
  basic Latin, is refused with 400 `FORMAT_ERROR` at `/party/name`.
- A close match returns the held name in basic Latin, converted with the EPC217-08 SEPA conversion
  table. The requester converts outgoing names the same way.
- The requester refuses a response whose close-match name has characters outside basic Latin when it
  has no character agreement with the payee's PSP (`INVALID_RESPONSE`).
- Matching folds accents and accepts two-letter spellings (`Mueller` for `Müller`). A name written
  with the conversion table (`Weis` for `Weiß`) is accepted as the same name.
- Words that differ only by letters that sound the same (`Stefan` and `Stephan`, `Meier` and
  `Meyer`) are a close match with reason code `PHONETIC_MATCH`, never a match; for business names
  only when both carry the same legal form.

The last two are switched on by `MatchConfig.epcRecommendations()`, which the EU responder uses by
default, and are off in `MatchConfig.defaults()`, so a UK matcher is not affected. See "Characters"
below.

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-protocol</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-rules-eu</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

The module has no JSON library. The messages are plain records whose components are the JSON
field names, so a mapper that reads records (Jackson does) can use them directly. Configure it to
leave out null fields and to reject unknown fields, because the specification answers an unknown
field with a format error:

```java
JsonMapper json =
    JsonMapper.builder()
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .changeDefaultPropertyInclusion(
            incl -> JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, null))
        .build();
```

## The API in brief

| | |
|---|---|
| Endpoint | `POST /vop/v1/payee-verifications` (`VopWire.PATH`), JSON |
| Request headers | `X-Request-ID` (a UUID) and `X-Request-Timestamp` |
| Request body | the payee's IBAN, **either** the payee's name **or** an identification code (LEI, BIC, or a code such as a VAT number), the responding and requesting PSPs' BICs, and optionally one line of information about the account (a sub-account) |
| Response | `partyNameMatch` (`MTCH`, `CMTC`, `NMTC`, `NOAP`) with `matchedName` on `CMTC` only, or `partyIdMatch` (`MTCH`, `NMTC`, `NOAP`) |
| Errors | `application/problem+json` with a `code`: `FORMAT_ERROR` or `TIMESTAMP_INVALID` (400), `CLIENT_INVALID` or `CLIENT_INCONSISTENT` (401) |
| Security | mutual TLS with eIDAS PSD2 QWAC certificates; no message signing and no OAuth |
| Time limit | 5 seconds from request to response, preferably 1 second or less |

Timestamps are ISO 8601 with a time zone and milliseconds without trailing zeros:
`2025-07-10T14:36:25.46Z`, not `.460Z`. `VopTimestamp` writes and checks them.

BICs of the two PSPs are exactly eleven characters on the wire (Rulebook AT-C002 and AT-D002). A
request with an eight-character BIC gets a 400 `FORMAT_ERROR`. You may give the library an
eight-character BIC; it writes it with the branch code `XXX`.

## Answering a request (responder)

```java
PayeeMatcher matcher =
    PayeeMatcher.builder()
        .rulePack(RulePack.classpath("eu"))
        .config(MatchConfig.epcRecommendations())
        .build();
EpcVopResponder responder =
    new EpcVopResponder(matcher, Set.of("LEI", "TXID"), Set.of() /* character agreements */);

VopWire.Response answer(String requestId, String timestamp, VopWire.Request body) {
  VopCheck check = EpcVopCodec.decodeRequest(requestId, timestamp, body); // VopException -> 400
  VopTimestamp.check(timestamp, Instant.now(), Duration.ofMinutes(5), Duration.ofSeconds(30));
  VopAccountLookup lookup = ledger.find(check.iban());   // your accounts
  return EpcVopCodec.encodeResponse(responder.respond(check, lookup));
}
```

`decodeRequest` checks every rule of the specification: exactly one of name and identification
code, lengths (140 characters for a name), no leading whitespace, a valid IBAN and BICs, one entry
at most in `others` and in the account information, a scheme code or a proprietary scheme name.
A broken rule throws `VopException`; `toProblemBody()` gives the error body, with a JSON pointer to
the field at fault. No detail repeats a name, an IBAN or a code.

How `EpcVopResponder` answers:

| Situation | Name check | Identification-code check |
|---|---|---|
| IBAN not held, or the account is closed, switched or not supported | `NOAP` | `NOAP` |
| Code type not among the supported schemes | n/a | `VopException`, 400 `FORMAT_ERROR` |
| No code of that type held for the payee | n/a | `NOAP` |
| Name matches, or the code is the same | `MTCH` | `MTCH` |
| Name close | `CMTC` with the name held | n/a |
| Name or code different | `NMTC` | `NMTC` |

- **Identification codes** are compared as the matching recommendations ask: case and everything
  other than letters and digits are ignored (`DE 123.456.789` equals `de123456789`). There is no
  close match on a code. List in `supportedSchemes` the code types you registered in the EPC
  Directory Service.
- **The name returned with `CMTC`** is the one the matcher found closest. On a joint account it is
  only the holder the payer named, never the other holders. The scheme requires a name with every
  close match, so the responder refuses a matcher whose disclosure policy would withhold it.
- **Characters.** Only the basic Latin set (`a-z A-Z 0-9 / - ? : ( ) . , ' +` and space) is
  exchanged unless two PSPs have agreed otherwise (API specification 3.1). You list the PSPs you
  have such an agreement with, by BIC, in the third constructor argument (Spring Boot:
  `payeematch.responder.eu.character-agreements`); the list is empty by default. A request from
  any other BIC whose name has a character outside the set is refused with 400 `FORMAT_ERROR`
  pointing at `/party/name`, before the account is looked up. The list is read only after the
  requester's certificate and BIC have been checked against the directory. For a BIC on the list
  the name is read as sent and a close match returns the name as held (cut to 140 characters); for
  everyone else the close-match name is converted with the EPC217-08 SEPA conversion table
  (accents removed, Greek and Cyrillic transliterated, `&` written as `+`, symbols the table does
  not keep as a full stop) and cut to 140 characters.
- **Matching** follows `MatchConfig.epcRecommendations()`: see the
  [configuration guide](configuration.md#eu-verification-of-payee). The responding PSP decides
  what counts as a match and carries the liability for its answer, so every setting can be changed.
  How the preset does on real EU entity names and synthetic personal names is in the
  [EU accuracy report](accuracy-report-eu.md).

## Sending a request (requester)

`EpcVopClient` (in `payee-match-requester`, needs `jackson-databind`) sends checks to the PSPs that
hold the payees' accounts:

```java
HttpClient http = HttpClient.newBuilder()
    .sslContext(tls.context()).sslParameters(tls.parameters())   // your QWAC, for mutual TLS
    .followRedirects(HttpClient.Redirect.NEVER)
    .build();
EpcVopClient client = EpcVopClient.builder(http, directory, Bic.parse("BNPAFRPP"))
    .bicResolver(IbanBicResolver.byPrefix(Map.of("DE37040044", Bic.parse("COBADEFFXXX"))))
    // .characterAgreements(List.of(...)) names the PSPs that accept characters beyond basic Latin
    .build();

EuVerificationResult r = client.verify(
    EuPayeeCheck.name(Iban.parse("DE89 3704 0044 0532 0130 00"), "Jürgen Müller")); // sent as "Jurgen Muller"
switch (r.outcome()) {
  case MATCH -> pay();
  case CLOSE_MATCH -> warn(r.matchedName().orElseThrow());
  case NO_MATCH -> warnNoMatch();
  case NOT_POSSIBLE -> warnNotChecked(r.failure());   // empty when the PSP answered NOAP
}
```

For each check the client:

1. finds the payee's PSP: the BIC given with `EuPayeeCheck.atBic(bic)`, or else the
   `IbanBicResolver`. The EDS lists PSPs by BIC, not by IBAN, so the BIC comes from the payer or
   from an IBAN-to-BIC table you hold, such as a national bank-code register.
   `IbanBicResolver.byPrefix` reads one keyed by country and bank code, the longest key winning;
2. reads the PSP's entry from your `EpcDirectory`. It skips a PSP without the responding role or
   outside its dates, takes the addresses of the chosen environment (live by default, or
   `environment(...)`) that are valid now and that answer for the payee's BIC (each EDS address lists
   the account-holding BICs it serves), and for an identification code checks that the PSP offers
   the code's scheme on today's date. The address is the full address as the EPC Directory Service
   stores it, path included (for example `https://vop.example.com/vop/v1/payee-verifications`),
   and is used as it is; the client adds nothing to it. It tries the primary address first and the
   backup after a failed attempt. `gateway(uri)` sends every request to a
   routing and verification mechanism (RVM) instead, with its full address likewise;
3. sends the request with an `X-Request-ID` and a fresh `X-Request-Timestamp`, retrying connection
   failures, timeouts, 429 and 5xx answers within the deadline (5 seconds by default, the
   scheme's limit) with the same request id. After several failures in a row a PSP is not called
   for a while;
4. checks the answer: a name check must get a name result, a close match must carry the name held,
   and a request id echoed in the answer must be its own.

Nothing about the other PSP's failure is thrown. A check that gets no answer has outcome
`NOT_POSSIBLE` and a `VerificationFailure`; an error answer also gives its EPC code
(`errorCode()`, for example `CLIENT_INCONSISTENT`):

| Situation | `failure()` |
|---|---|
| No BIC for the IBAN, the BIC is not in the directory, or it cannot respond now (no responding role, outside its dates, no address for the environment) | `NOT_IN_DIRECTORY` |
| The PSP does not check the identification code's scheme | `NOT_SUPPORTED` |
| The directory or resolver threw | `DIRECTORY_UNAVAILABLE` |
| 400 (`FORMAT_ERROR`, `TIMESTAMP_INVALID`) | `REJECTED` |
| 401 (`CLIENT_INVALID`, `CLIENT_INCONSISTENT`) | `UNAUTHORIZED` |
| 5xx, timeout or connection failure after the retries | `RESPONDER_ERROR`, `TIMEOUT`, `CONNECTION_FAILED` |
| Answer that breaks the specification or is over 16 KiB | `INVALID_RESPONSE` |
| Calls to the PSP paused after failures | `CIRCUIT_OPEN` |

`toString()` of a check or result never shows the name. Unlike the UK client there is no cache of
answers: the scheme asks for a check before each payment.

**Bulk requests.** The scheme has no bulk message between PSPs: a payer's bulk request is one inter-PSP
request for each IBAN (Rulebook 3.2). `client.verifyAll(List<EuPayeeCheck>)` sends them side by side and
returns the results in the same order, each with its own request id. A payee that could not be checked
gives a result with its failure and does not stop the others. At most `EuPayeeVerificationClient.MAX_BULK`
(1,000) checks go in one call; split a larger file.

Without the client, `VopCheck.ofName(iban, name, responderBic, requesterBic)` or
`VopCheck.ofIdentifier(...)` builds a request; `EpcVopCodec.encodeRequest`, `requestIdHeader` and
`timestampHeader` give its body and headers, and `EpcVopCodec.decodeResponse` checks the answer.

## Checking the requester (QWAC and directory)

The scheme has no message signing and no OAuth. Requesting and responding PSPs authenticate each
other with mutual TLS: the requester presents an eIDAS PSD2 certificate (a QWAC, ETSI TS 119 495)
whose subject carries its PSD2 identifier, such as `PSDDE-BAFIN-123456`. The responding PSP must
then check that this authorisation number and the BIC in `requestingAgent` are listed together in
its local copy of the EPC Directory Service (EDS).

- `EpcDirectory` is how the library reads your copy of the EDS. `StaticEpcDirectory` holds one in
  memory, built from `VopParticipant` entries; build a new one when your copy is refreshed. An
  entry follows the EDS local file: the `participantBic`, its PSD2 identifiers, the BICs it
  answers for (`accountHoldingBics`, for a routing and validation mechanism), its roles
  (`REQUES`, `RESPON`), readiness and leaving dates, its API addresses (`VopEndpoint`: live or
  test, API version, priority, validity) and its options (`VERLEI`, `VERBIC`, `VCTXID` and so
  on, each from a readiness date to an optional leaving date). The directory finds an entry by
  its own BIC or by one it answers for. The older four-argument constructor still works and
  means one live address and options in force at all times. To build the entries from the
  EDS file, see [Reading the EDS file](#reading-the-eds-file).
- The requester uses the records of its environment (`environment(...)`, live by default) that
  are valid now, tries priority 1 first and moves to the next after a failed attempt. It does not
  call a participant that lacks the `RESPON` role or is outside its dates, and sends an
  identification code only inside the dates of the matching option.
- The responder refuses a requester that lacks the `REQUES` role or is outside its dates with 401
  `CLIENT_INVALID`. An entry that names no roles is read as having both.
- `Psd2Certificate.from(certificate)` (in `payee-match-security`) reads the PSD2 identifier, the
  PSP roles, the competent authority and whether the certificate declares itself a qualified
  website authentication certificate. It parses the certificate with the JDK alone.
- `EpcClientCheck.check(clientCertificate, requestingBic)` (in `payee-match-responder`) applies the
  rule:

| Situation | Error |
|---|---|
| No client certificate, or none with a PSD2 identifier | 401 `CLIENT_INVALID` |
| Neither the BIC nor the certificate's identifier is in the directory | 401 `CLIENT_INVALID` |
| The BIC is listed with other identifiers, or the identifier belongs to another BIC | 401 `CLIENT_INCONSISTENT` |
| The BIC is listed with the certificate's identifier | allowed; returns the directory entry |

Whether the certificate is trusted, valid and not revoked is decided before this, by your TLS trust
configuration: trust the qualified trust service providers on the EU trusted lists that issue PSD2
certificates. Construct the check with `requireQwac` true to also insist on the qualified
statements of a QWAC.

## The endpoint

`EuResponderEngine` (in `payee-match-responder`) answers one request from its raw parts, without a
web framework: the body, the two headers and the client certificate. In order it requires a client
certificate, reads and checks the request, runs `EpcClientCheck`, checks the timestamp window and
that the request is addressed to one of your BICs, looks the IBAN up within a time budget, and
answers with `EpcVopResponder`. Every response carries `X-Request-ID` and `X-Response-Timestamp`;
errors are `application/problem+json` with the EPC code. An account lookup that fails or runs out
of time is answered with `NOAP`, which the scheme allows for any reason, rather than with an error.

With Spring Boot, the responder starter serves it on `POST /vop/v1/payee-verifications`. Declare
an `EuAccountDirectory` over your accounts and an `EpcDirectory` over your copy of the EDS (your own
bean, or the starter reads the EDS file when `payeematch.responder.eu.directory.file` is set), then:

```yaml
payeematch:
  responder:
    enabled: false            # turns the UK endpoint off; leave it on to serve both
    mode: direct              # or proxy, behind a gateway that terminates mutual TLS
    lookup-timeout: 1s
    eu:
      enabled: true
      bics: [COBADEFFXXX]     # the BICs you answer for
      identification-schemes: [LEI]
      # proxy mode: the header the gateway forwards the client certificate in,
      # URL-encoded PEM (nginx $ssl_client_escaped_cert) or Base64 DER
      # client-certificate-header: x-client-cert
      # character-agreements: [DEUTDEFFXXX]   # PSPs you agreed to exchange other characters with
      # directory:            # or declare an EpcDirectory bean; see "Reading the EDS file"
      #   file: /var/eds/EDS-VOP-V1-F-2026-07-09.xml
      #   checksum-file: /var/eds/sha256sum.txt
      #   reload: 1h          # look for a newer file at the same path; off by default
      # require-qwac: true
      # timestamp-max-age: 60s
      # timestamp-max-ahead: 10s
      # matching:             # same settings as payeematch.matching; EPC preset and eu pack by default
      #   rule-pack: eu
```

In `direct` mode the starter requires `server.ssl.client-auth=need`; trust the qualified trust
service providers that issue PSD2 certificates. In `proxy` mode the gateway must authenticate the
requester and forward its certificate, and only the gateway may reach the responder, since the
forwarded header is trusted as it is. Audit records and metrics are shared with the UK endpoint:
the record's client is the requesting BIC, its reason code the VOP result code (`MTCH`...), and with
`payeematch.responder.audit.identifier-key` set it carries a keyed hash of the IBAN, never the IBAN.

## Testing with the sandbox

The [sandbox](sandbox.md#eu-verification-of-payee) answers EU requests for made-up IBANs, one for
each situation a requester must handle, over mutual TLS with a throwaway PSD2 certificate.

A character agreement can be tried too: `PayeeMatchSandbox.builder().euCharacterAgreement(bic)` (or
`--eu-character-agreement` for the standalone sandbox) makes the sandbox accept names beyond basic
Latin from that requester and return close-match names as held; `euClientBuilder()` then sends such
names as given. Without it the sandbox refuses them with 400 `FORMAT_ERROR`, as the scheme requires.

## Reading the EDS file

`EdsFileLoader` reads the daily EDS file for VOP (EPC057-25: `EDS-VOP-V1-F-<date>.xml`, `.json` or
`.csv`) into the entries of the directory:

```java
EdsFile file = EdsFileLoader.load(Path.of("EDS-VOP-V1-F-2026-07-09.xml"));
StaticEpcDirectory directory = file.directory();
```

- **Spring Boot and reloading.** `FileEpcDirectory` is an `EpcDirectory` over a file that it reads
  again when the file changes (`reloadEvery(Duration)`, or `reloadIfChanged()` from your own job). A
  new file that breaks a rule is logged and the last good directory stays in use. The responder
  starter creates one from `payeematch.responder.eu.directory.file` (with `format`, `checksum-file`
  and `reload`) unless you declare an `EpcDirectory` bean, and refuses to start on a bad file. Write
  a downloaded file to a temporary name and move it into place, so a half-written file is never
  read. Demo Bank takes the same from `demo.eu.directory-file`, and its inline `demo.eu.directory`
  entries accept roles, dates, options, account-holding BICs and several addresses.
- **It reads; it does not download.** A registered participant fetches the zip from the EDS
  download service, unpacks it and may check the file against `sha256sum.txt` with
  `EdsFileLoader.verifyChecksum(file, sha256sum)`. Fetching, scheduling and swapping in the new
  directory are yours. The files come with their own end-user licence (`EULA_EDS.txt`), which
  governs the data; no EDS data is part of this library.
- **Three formats, one result.** XML, JSON and CSV give the same participants. The format is taken
  from the file extension, or given: `EdsFileLoader.load(path, Format.CSV)`.
- **The NANs are the authorisations.** The `nans` of a participant become its `authorisations`,
  which the responder compares with the PSD2 number in the caller's certificate.
- **Each address names the banks it serves.** `accountHoldingBics` of an address is kept on the
  `VopEndpoint`, and the requester takes only the addresses that answer for the payee's BIC. An
  address that lists other BICs than the payee's is not used for the payee. The BICs of all
  addresses together are the participant's `accountHoldingBics`.
- **Only VOP addresses are kept.** Addresses for any operation other than
  `postVerificationOfPayeeRequests` and roles this library does not know are skipped.
- **A bad file is rejected whole** with `EdsFormatException`: a BIC that is not eleven
  characters, a NAN, role, option or date that does not follow the schema, an address that is not
  https, a missing account-holding BIC, a product other than `eds-vop-v1`, a file that is not a
  full file, or the same BIC twice. The message names the participant and the field, not the value.
  `file.directory()` also refuses two participants answering for one BIC.
- **Safe to read.** XML with a document type declaration is refused (no external entities), files
  over 256 MiB are refused, and no network access is made.
- **CSV:** comma separated, UTF-8, a header row with the field names of EPC057-25 section 6.1
  (the columns are found by name), quoting as in RFC 4180. One row per address and per
  account-holding BIC; several values in a cell are separated by `||`, an option reads
  `CODE|READINESS|LEAVING`. The EPC specification does not state the delimiter and quoting rules, so
  this follows the EPC example spreadsheet (its header names and `||` separators) and the API
  description (comma separated values). The EPC example files (XML, JSON and the spreadsheet written
  out as CSV) all load and give the same participants; no real CSV download has been tried. The
  reader accepts what the EPC example does: a blank cell on a later row of a participant (the leaving
  date, say) does not disagree with a filled one, and a different note does not make a new address,
  but two different filled values are refused. Tell us if a real file differs. A CSV file carries no file date, so `EdsFile.fileDate()` is empty.
- **JSON** needs `tools.jackson.core:jackson-databind` 3.x on the class path; XML and CSV need
  nothing.
- The reader follows the EPC XSD and JSON schema of 22 July 2025. It checks the rules in them
  itself and does not bundle the schema files.

## Routing and verification mechanisms (RVM)

A bank may use a routing and verification mechanism (RVM) instead of calling other banks directly, or
answer through one. The library has no RVM logic of its own; it gives you the pieces.

- **Sending through an RVM.** `gateway(uri)` on the requester sends every request to the RVM's full
  address instead of the payee PSP's. The directory is still read for the payee PSP (role, dates,
  supported codes) unless you leave it to the RVM.
- **Answering for several banks.** An RVM or a hosting bank lists in its directory entry the BICs it
  answers for (`accountHoldingBics`), next to its own BIC (the EDS `participantBic`). The directory finds
  the entry by either, so a request addressed to a hosted bank is answered by the host. The
  certificate is checked against the BIC in the request `requestingAgent`, as the specification says.
- **Which BIC arrives.** Which BIC appears in a request that came through an RVM depends on the
  arrangement between the requesting bank and its RVM, and the documents do not decide it. List in
  `character-agreements` and in your directory whichever BIC actually arrives.
- **The agreements.** The EPC's agreement with an RVM applicant (EPC098-25) is a legal contract with
  no technical rules for the library. The arrangement between a bank and its RVM is a separate
  contract; liability, fees and onboarding are yours to settle there.

## The directory and the BIC list

The directory is your copy of the EPC Directory Service (EDS). The library reads it through
`EpcDirectory`, and `StaticEpcDirectory` holds it in memory.

- **Reading the file.** `EdsFileLoader` reads the EDS file you downloaded into `VopParticipant`
  entries (see [Reading the EDS file](#reading-the-eds-file)); the library does not download it.
  Swap in a new directory when the file is refreshed.
- **BICs are BIC11 on the wire** (eleven characters). A request with an eight-character BIC is
  refused with 400. A directory lookup treats `COBADEFF` and `COBADEFFXXX` as the same bank.
- **The BIC list and the requester check.** A responder refuses a requester unless the BIC in the
  request and the PSD2 number in its certificate are listed together (`CLIENT_INCONSISTENT`; neither
  listed gives `CLIENT_INVALID`). Your character agreements are read only after that check passes.
- **Identification codes** are offered by option code (`VERLEI`, `VERBIC`, `VCTXID` and so on,
  `VCPROP` for any proprietary code), each from a readiness date to an optional leaving date.

## What the library does not cover

These belong to the participant, not to the code. Do not assume the library handles them.

- Adherence to the scheme and registration with the EPC (Rulebook 4.4 and 4.5, Annex I, EPC071-25).
- Liability and indemnity between participants (Rulebook 4.9) and fees (Rulebook 5.4).
- Reporting incidents to the EPC (Rulebook 4.7 and 4.8) and the dispute process.
- Agreements with RVMs (Rulebook 4.7 items 24 and 25; 4.8 items 12 and 13).
- Terms and conditions with payers, and know-your-customer (Rulebook 4.7 and 4.8).
- The EV TLS certificate of your endpoint and the gateway or proxy that terminates TLS.
- Whether certificates are valid and not revoked: your TLS trust configuration decides that.
- Keeping your copy of the EDS up to date, and the EPC risk management annex (restricted to
  participants).
- What your application logs and keeps about a payee: the library logs no payee data, but some of its
  types print it if you print them, and the EPC recommends a payload audit trail. See
  [Logging and personal data](logging-and-personal-data.md).
- How you word the result to your customer. The Demo Bank texts are an example; the Rulebook
  (PT-01.07 and PT-01.07R) requires that for No Match, not possible and no answer the payer is told
  that paying may send the money to an account not held by the payee.
- Using the result: only you decide whether a payment goes ahead, and the data in a request may
  be processed and stored only to answer it and for disputes (Rulebook 4.7 item 19, 4.8 item 17).
  The EU client keeps no cache of answers for that reason.

## What you need to arrange from the EPC

Some material is available only to registered EPC participants, so the library does not include it
and the project cannot obtain it for you. You arrange it from your own EPC account:

- **The EDS file and its licence.** Download the daily full file for scheme VOP (XML, JSON or CSV)
  and its checksum from the EPC Directory Service, and accept the EDS licence there. The library
  reads the file ([Reading the EDS file](#reading-the-eds-file)) but does not fetch it.
- **A real-file check.** The loaders were tested with the EPC's published example files. Load one
  genuine file from your account in your test environment before you rely on it.
- **The restricted documents.** The EPC risk management annex and the participant-only parts of the
  scheme documentation.
- **Which BIC arrives through an RVM.** If you use a routing and verification mechanism, the public
  documents do not say whether a request carries the original bank's BIC or the RVM's own. Confirm it
  with your RVM operator or the EPC, and list that BIC in your directory and character agreements
  (see [Routing and verification mechanisms](#routing-and-verification-mechanisms-rvm)).
- **Conformance.** No public EPC conformance suite is known to the project. Use
  [the conformance table](eu-requirements-conformance.md) as a checklist and confirm the rows that
  depend on participant-only documents against your copies.
- **Your own data.** The accuracy figures use company names and synthetic names. Measure the
  matching on your own payee names before you switch phonetic matching on.
