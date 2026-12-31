# Changelog

All notable changes to payee-match. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Breaking changes are allowed before 1.0 and are listed under **Breaking**. Put new entries under
*Unreleased*; at each release, move them to a heading with the version and date (see
[RELEASING.md](RELEASING.md)).

## Unreleased

## 0.2.0 (2026-12-31)

Still a release for evaluation (see [Evaluating payee-match](docs/evaluating.md)). It brings a security fix for the
Spring Boot starter, and better matching of split names, short forms and legal forms.
Some names now get a different answer than in 0.1.0, for every account type and most of all for `UNKNOWN`: test it
on your own data before you upgrade. No public class, method or setting was removed or changed.

- **Security: Spring Boot 4.2.1 with Tomcat 11.0.30** (`payee-match-responder-spring-boot-starter`): 0.1.0
  brings Tomcat 11.0.27, which has known vulnerabilities (among them GHSA-hjgg-fgrg-v37h), unless your
  application manages a newer version. Tomcat 11.0.29 fixes only part of them. If you stay on 0.1.0, move
  your application to Spring Boot 4.2.1, or set `tomcat.version` to 11.0.30 if it uses the Spring Boot
  parent. Jackson is now 3.1.9 in every module that uses it.
- **Names split or joined differently** (`payee-match-core`): a name written as two or three words on
  one side and as one word on the other (`Abdul Rahman` and `Abdulrahman`, `De Souza` and `Desouza`,
  `Green Wood Ltd` and `Greenwood Ltd`) is now a `CLOSE_MATCH` with the new reason code
  `WORD_SPACING_DIFFERENT`. It was `NO_MATCH`. With the default disclosure policy, such a close match
  returns the registered name.
- **More short forms in the UK rule pack**, which the EU pack builds on: women's names that share a short
  form with a man's (`Sam` for `Samantha`, `Alex` for `Alexandra`), spellings and abbreviations of
  `Mohammed` (`Md`, `Mohd`), common West African short forms (`Emeka` for `Chukwuemeka`) and `Univ` for
  `University`. The pack version is now `uk@0.2.0`.
- **Legal forms written before the name** (EU pack): `SARL Boulangerie Martin`, `SA Dupont` and `UAB Baltic
  Foods` are now read like `Boulangerie Martin SARL`. A form of up to three letters may be part of the name
  (`SAS Institute`), so it gives a full match only when both names carry it, otherwise a close match. The
  forms are listed in the new pack file `leading-legal-forms.txt`. The pack version is now `eu@0.2.0`.
- **A surname alone needs a person** (`surnameAloneIsCloseMatch`, on in the EPC preset): when the account
  type is `UNKNOWN`, one typed word that is the last word of the registered name is no longer a close match,
  because the name may be a business (`Hotel` for `Spa Hotel`), and a close match returns the registered name.
  It still is with a typed title (`Mme Dupont` for `Marie Dupont`), and for `PERSONAL` accounts. If you do not
  record account types, more payers who type only a surname now get `NO_MATCH`.
- **A middle word that only one name has** is at most a `CLOSE_MATCH` when the account type is `UNKNOWN` and
  the typed name has no title. `Grand Hotel` for `Grand Spa Hotel` was a `MATCH`, because `Spa` was read as a
  middle name. `John Smith` for `John Paul Smith` is now a close match there too, and returns the registered
  name with the default disclosure policy. `PERSONAL` and `BUSINESS` accounts are unchanged.
- **Speed**: ordinary checks take about as long as in 0.1.0. The largest requests the limits allow are about 10%
  to 25% slower, because of the check for split names. See the [performance report](docs/performance-report.md).

## 0.1.0 (2026-12-28)

The first release, for evaluation: test it on your own data and compare it with your current setup
(see [Evaluating payee-match](docs/evaluating.md)). There is nothing to upgrade from.

- **Matching engine** (`payee-match-core`): `MATCH`, `CLOSE_MATCH` or `NO_MATCH` with a score and
  reason codes, thresholds, disclosure policy and limits, and the UK and EU rule packs as plain files
  you can copy, extend and combine.
- **UK** (`payee-match-core`, `payee-match-responder`, `payee-match-requester`): Confirmation of Payee answers, account
  number checks, modulus checking with Vocalink's tables, and a requester and responder.
- **EU** (`payee-match-core`, `payee-match-responder`, `payee-match-requester`): Verification of Payee requests and
  answers after the EPC rulebook and API, the EPC matching recommendations as switches in
  `MatchConfig.epcRecommendations()` (SEPA conversion, matching by sound, abbreviations as a close
  match), directory handling with an EDS file loader (XML, JSON and CSV), character agreements and
  routing mechanisms.
- **Hosting and sending**: `payee-match-responder`, a Spring Boot starter, `payee-match-requester`,
  with mutual TLS, OAuth tokens and message signatures built in.
- **Tools**: a sandbox with test accounts and faults, a demo bank, and a testkit that measures
  accuracy on your own labelled data.
- **Documentation**: the guides under `docs/`, with the [UK](docs/uk-requirements-conformance.md) and
  [EU](docs/eu-requirements-conformance.md) conformance tables and the accuracy reports.

Package root `com.khatechlabs.payeematch`, Maven group `com.khatechlabs`.
