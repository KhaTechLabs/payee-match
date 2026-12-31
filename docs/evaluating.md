# Evaluating payee-match

payee-match is an evaluation release. It is meant for banks and fintechs to try on their own data
and compare with what they use today, such as an in-house matcher or an aggregator. This page says
how to do that, and what is not yet known.

If it performs well on your real data, you can use it in production: it is built for that. It is not
certified by any payment scheme, and it has not been validated by a participant on real
payees. Do not let it decide a payment until you have measured it yourself.

## What the project has measured

The accuracy reports use public registers (Companies House, GLEIF) and names written by the project:

- [UK accuracy report](accuracy-report.md)
- [EU accuracy report](accuracy-report-eu.md)
- [Performance report](performance-report.md)

They show that the method works and where it is weak. They are **not** the accuracy you will see on
your payees: real customers' names, typos and account types differ from these sets. Measure your own.

## Known limits

- **No real personal-name data.** Personal names are measured on synthetic and hand-written pairs
  only. Nicknames, transliteration and phonetic matching need your data to judge.
- **A split name with a typo.** `Abdul Rahman` and `Abdulrahman` are a close match, but only when the
  spelling is otherwise the same: `Abdul Rahmen` against `Abdulrahman` is `NO_MATCH`.
- **Ambiguous business abbreviations are left out.** `Med` for `Medical` and `Consulting` for
  `Consultancy` are not treated as equal, so such names are usually `NO_MATCH`. Add them to [your own rule
  pack](configuration.md#adding-and-removing-rules) if they are safe for your customers.
- **Scheme documents that need membership are not included.** The UK Confirmation of Payee rules
  and API specification, and the EPC's participant-only material, are for you to check against. The
  rows marked "Check" in [UK conformance](uk-requirements-conformance.md) cannot be settled
  without them. [EU conformance](eu-requirements-conformance.md) lists the same for the EPC.
- **The EDS loader was tried on the EPC's example files**, not on a file from a registered
  download. Load one real file in your test environment first.
- **The EU matching recommendations are switches you turn on.** `MatchConfig.epcRecommendations()`
  enables SEPA conversion, phonetic matching and abbreviations as a close match. They are off by
  default so that UK behaviour does not change.
- **Which BIC arrives through a routing and verification mechanism (RVM)** is not settled by the
  public documents. See the [EU guide](eu-verification-of-payee.md).
- **Early API.** Before 1.0 a new release may change method names or settings. Pin a version and read the [changelog](../CHANGELOG.md) before you upgrade; it lists each break.

## A way to compare

1. **Collect pairs.** Take a sample of real pairs: the name a payer typed and the name on the
   account. Ask a person to label each with what a careful reviewer would answer. Include the hard
   cases: initials, typos, word order, nicknames, joint accounts, trading names and look-alikes.
2. **Measure.** Put the pairs in the testkit's CSV format and run `AccuracyCli`. It reports false
   acceptance, false rejection, false close matches and friction, grouped by your own categories.
   See the [testkit guide](../payee-match-testkit/README.md) for the format and the options, and
   its section on [privacy with real data](../payee-match-testkit/README.md#privacy-with-real-data).
3. **Compare with your current setup.** Run your current matcher or aggregator over the same pairs
   and compare its answers with the labels, with the same metrics. Look at the pairs where the two
   disagree, one by one. The testkit does not call another system for you: you supply those
   answers.
4. **Run in shadow.** Before it affects anyone, call the matcher on live requests in your
   application, keep your current answer as the one you use, and record both outcomes. Record the
   outcome and reason codes, not the names.
5. **Tune.** Adjust the thresholds, the [disclosure policy](configuration.md) and your own
   [rule pack](getting-started.md#your-own-rules) on what you find, then measure again.

The `--sweep` option shows how the match threshold moves false acceptance and false rejection, which
helps choose a setting.

## Handling data during the test

- Treat real names and account numbers as personal data. Check with your data protection team where
  the test runs and who can see the results.
- The library logs no payee data, but some of its types print it if you print them. See
  [logging and personal data](logging-and-personal-data.md).
- The testkit reports include no names unless you pass `--examples`.
- Do not put real names or account numbers in issues, pull requests or logs you share with us.

## Telling us what you find

Open an issue with the **Evaluation result** or **Wrong outcome** form. Give counts, categories,
outcomes and reason codes, not names. A pair you cannot share can be described instead: "a
two-word personal name, one letter different, returned `NO_MATCH` with `TOKENS_UNMATCHED`".

Report a vulnerability privately, as the [security policy](../SECURITY.md) says.
