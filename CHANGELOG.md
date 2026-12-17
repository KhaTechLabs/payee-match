# Changelog

All notable changes to payee-match. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Breaking changes are allowed before 1.0 and are listed under **Breaking**. At each release, move the
entries under *Unreleased* to a heading with the version and date (see [RELEASING.md](RELEASING.md)).

## Unreleased

### Breaking

- **New group and package.** The Maven `groupId` is now `com.khatechlabs` and the Java package root is
  `com.khatechlabs.payeematch` (was `com.khalabs` and `com.khalabs.payeematch`). Change your
  dependencies and imports. The `payeematch.*` configuration properties and the artifact ids are
  unchanged.
- **EU directory addresses are used as stored.** `EpcVopClient` calls the address in the directory
  entry (and the `gateway` address) exactly as given and no longer adds `/vop/v1/payee-verifications`.
  Give the full address, path included, as the EPC Directory Service stores it. The Demo Bank local
  configuration and the sandbox were changed to match.
- **Eleven-character BICs on the wire.** A request with an eight-character BIC is refused with 400
  `FORMAT_ERROR` pointing at the BIC field, and the client always writes the eleven-character form
  (`BNPAFRPP` goes out as `BNPAFRPPXXX`). The library still accepts eight-character BICs as input.
- **`EpcVopResponder.NameCharacters` is removed**, with the Spring Boot property
  `payeematch.responder.eu.name-characters`. The third constructor argument is now a `Set<Bic>` of
  PSPs you have a character agreement with (property `character-agreements`). The responder now
  refuses a name outside basic Latin from any other PSP with 400 `FORMAT_ERROR` at `/party/name`.
- **Names are written with the EPC217-08 SEPA conversion table.** `SepaCharacters.toBasic` and the
  names the requester sends and the responder returns follow the table: `ß` becomes `s` (it was
  `ss`), and symbols such as `"`, `*` and `!` become `.` (they were removed). A name outside basic
  Latin is sent as given only to a PSP listed in `EpcVopClient.Builder.characterAgreements`.
- **`VopParticipant` is richer.** The record now carries endpoints, options, roles, account-holding
  BICs and dates, and `endpoint()` is replaced by `addresses(environment, version, now)`. The
  four-argument constructor still works. `StaticEpcDirectory.size()` counts the BICs it answers for.
- **`MatchConfig` has three more components**, `sepaConversionEquivalent`, `phoneticMatch` and
  `abbreviationIsCloseMatch`, and `MatchingProperties` three more properties. Code that calls the full `MatchConfig` constructor must
  add them; `defaults()` and the `with...` methods are unchanged.
- **Sandbox responders and Demo Bank EU answers** return close-match names in basic Latin (they used
  to return them as held), and the sandbox no longer accepts names outside basic Latin from its
  requesters.
- **In the EPC preset a business name written with an abbreviation is a close match.** `Acme Intl
  Ltd` against `Acme International Ltd` (and `Gebr.` for `Gebrüder`) was a match and is now a close
  match with `ABBREVIATION_EXPANDED`, as EPC288-23 lists it. `MatchConfig.abbreviationIsCloseMatch`
  (property `payeematch.matching.abbreviation-is-close-match`) is on in `epcRecommendations()` and off
  elsewhere, so the UK is not affected.
- **Close-match texts in the Demo Bank** for No Match, not possible and no answer now say the money
  may go to an account not held by the payee.

### Added

- **UK rule pack: `St` as `Saint`, `1st`/`2nd`/`3rd` as `first`/`second`/`third`, and `Siobhan`,
  `Shivaun`, `Shevaun`, `Sioban` as one name.** `St Mary's Church` against `Saint Mary's Church` and
  `1st Choice Builders Ltd` against `First Choice Builders Ltd` are now `MATCH` (a close match in the
  EPC preset), and `Siobhan Murphy` against `Shivaun Murphy` a close match. This changes UK answers on
  purpose (the UK answer snapshot differs in 6 pairs); the EU pack inherits the entries.
- **EU directory model.** Roles (`REQUES`, `RESPON`), readiness and leaving dates, live and test
  environments, API version, priority with a backup address, option codes with dates (`VERLEI`,
  `VERBIC`, `VC...`, `VCPROP`) and the BICs a participant answers for (for a routing and
  verification mechanism). The requester uses the records of its environment that are valid now and
  moves to the backup address after a failed attempt; the responder refuses a requester without the
  requesting role. `EpcVopClient.Builder.environment(...)` chooses live or test.
- **Bulk requests.** `EuPayeeVerificationClient.verifyAll(List<EuPayeeCheck>)` sends one request per IBAN
  side by side and returns the results in order (at most 1,000 per call).
- **A file-backed directory.** `FileEpcDirectory` reads an EDS file and reads it again when it changes
  (`reloadEvery`), keeping the last good directory if a new file is bad. The responder starter creates
  one from `payeematch.responder.eu.directory.file` (`format`, `checksum-file`, `reload`) unless you
  declare an `EpcDirectory` bean. Demo Bank takes `demo.eu.directory-file`, and its inline
  `demo.eu.directory` entries now accept roles, dates, options, account-holding BICs and several
  addresses. The sandbox directory lists roles (`RESPON` for the sandbox, `REQUES` for requesters).
- **Sandbox character agreement.** `PayeeMatchSandbox.builder().euCharacterAgreement(bic)` and
  `--eu-character-agreement` let the sandbox exchange names beyond basic Latin with a requester.
- **Reading the EDS file.** `EdsFileLoader` (package `com.khatechlabs.payeematch.protocol.eu.eds`) reads the
  EDS file for VOP in XML, JSON and CSV into `VopParticipant` entries and a directory. The NANs become
  the authorisations, and each address keeps the account-holding BICs it serves (`VopEndpoint.serves`,
  `VopParticipant.addresses(..., payeeBic)`), which the requester now uses. A file that breaks the
  EPC schema is rejected whole (`EdsFormatException`). It reads a file; it does not download one.
  `jackson-databind` is an optional dependency of the protocol module, needed only for JSON.
- **Character agreements** on the responder, the requester and in Spring Boot and Demo Bank
  configuration (see Breaking).
- **Matching by the SEPA conversion table.** A name written with the table (`Weis` for `Weiß`, and
  `ĳ` as `i`) is accepted as the same name. Controlled by `MatchConfig.sepaConversionEquivalent`.
- **Matching by sound.** Words that differ only by letters that sound the same (`Stefan` and
  `Stephan`, `Meier` and `Meyer`) are a close match with the new reason code `PHONETIC_MATCH`, never
  a match; for business names only when both carry the same legal form. Controlled by
  `MatchConfig.phoneticMatch`.
- Both are on in `MatchConfig.epcRecommendations()` and off in `MatchConfig.defaults()`, so a UK
  matcher is not affected (the UK outcome snapshot is unchanged).
- **Identification codes** are checked as reference fields (EPC217-08 6.3): basic Latin, no leading
  or trailing `/`, no `//`.
- **Natural persons:** an identification-code check on a natural person's account answers `NOAP`.
- **Sandbox certificates** carry the extended key usage for client and server authentication.
- Documentation: [EU requirements and conformance](docs/eu-requirements-conformance.md), and new
  sections in the [EU guide](docs/eu-verification-of-payee.md) on routing mechanisms, the directory
  and what the library does not cover.

### Fixed

- `Ŀ` and `ŀ` (L with middle dot) match their table form `L` and `l` when
  `sepaConversionEquivalent` is on.
- `Ŧ` and `ŧ` (Sami) are read as `T` and `t` in matching and in `LatinText`.
- **The EDS CSV reader accepts the EPC example file.** The example is not consistent with itself: a
  participant has its leaving date on some rows and not on others, and one address has a different
  note on two rows. A blank cell no longer disagrees with a filled one and a note no longer makes
  a new address; two different filled values are still refused.
- **Demo Bank no longer lets a payee reach a debug log.** With debug logging on for Spring MVC, the
  request form (name, IBAN, account number) was printed through the record's `toString`. The forms, the
  answer view and the ledger accounts now print no values, and a test checks the log lines of every
  path.
- **A close-match name beyond basic Latin from a PSP without a character agreement is refused.**
  `EpcVopClient` now gives `INVALID_RESPONSE` for it, as EPC288-23 II asks (a response in other
  characters is rejected unless the PSPs agreed otherwise). It used to read the name.
- Timing margins of sandbox and EU responder tests, which failed now and then on a loaded machine.
