# Calibration report: UK rule pack 0.1.0

Status: **first pass on synthetic data.** Date: 2026-12-09. Engine and rule pack at version `uk@0.1.0`.

## Read this first

The data behind this report is synthetic. The name lists were written by the project and the labels
come from the mutation that produced each pair, not from human review (see the
[testkit README](../payee-match-testkit/README.md)). The figures show how the engine behaves on those
mutation types and where its decision boundaries sit. They do **not** show how it will perform on real
payee names. Use this report to understand the trade-offs, and repeat the same runs on your own
labelled data before choosing thresholds for production.

## Method

- 20,000 pairs, seed 42: about 70% personal and 30% business names, 40% trivial differences, 25%
  real variations, 25% different entities, 10% spoof attempts.
- Account types as labelled, unless stated.
- Reproduce everything below with:

```bash
mvn -DskipTests package
CP="payee-match-core/target/classes;payee-match-rules-uk/target/classes;payee-match-testkit/target/classes"
java -cp "$CP" com.khatechlabs.payeematch.testkit.AccuracyCli --synthetic 20000 --seed 42 --sweep
```

(Use `:` instead of `;` in the classpath on Linux and macOS.)

## Defaults under test

Match threshold 0.92, close-match threshold 0.78 (`MatchConfig.defaults()`).

| Metric | Result |
|---|---|
| False acceptance (different entity or spoof returned `MATCH`) | 0.000% |
| False rejection (same entity returned `NO_MATCH`) | 0.026% (3 pairs) |
| Friction (same entity, not a clean `MATCH`) | 23.18% |
| False close (different entity returned `CLOSE_MATCH`) | 10.64% overall |
| Spoof leak | 0.000% |

## Findings

### 1. The thresholds are not what produces most `CLOSE_MATCH` results

An initial, a nickname, a typo, a changed word order, a trading name and a legal-form mismatch each
**cap** the outcome at `CLOSE_MATCH` whatever the score is (see
[reason codes](reason-codes.md)). That is why friction stays at 23.18% for every match threshold from
0.84 to 0.92. Friction rises only above 0.94, where `John Smith` against `John Andrew Smith` (score
0.933) no longer reaches `MATCH`.

Consequence: the match threshold decides little on its own. What matters is the set of caps, which are
design decisions, and the weights that set the scores.

### 2. Match threshold: 0.92 sits in a flat region with thin margin

| Match threshold | FAR | FRR | False close | Friction |
|---|---|---|---|---|
| 0.84 | 0.731% | 0.026% | 9.57% | 23.18% |
| 0.88 | 0.106% | 0.026% | 10.48% | 23.18% |
| 0.90 | 0.000% | 0.026% | 10.64% | 23.18% |
| **0.92** | **0.000%** | **0.026%** | **10.64%** | **23.18%** |
| 0.94 | 0.000% | 0.026% | 10.64% | 24.59% |
| 0.96 | 0.000% | 0.026% | 10.64% | 24.64% |

A few different-entity pairs score between 0.88 and 0.90 without any cap, so FAR first appears at
0.88. A threshold of 0.92 keeps a margin of roughly 0.02 above them. Going lower buys nothing here and
costs safety; going above 0.93 adds friction. **Recommendation: keep 0.92.**

### 3. Close-match threshold: a policy choice between two kinds of mistake

| Close threshold | FAR | FRR | False close | Friction |
|---|---|---|---|---|
| 0.60 | 0.000% | 0.000% | 14.66% | 23.18% |
| 0.70 | 0.000% | 0.000% | 11.14% | 23.18% |
| 0.74 | 0.000% | 0.000% | 11.14% | 23.18% |
| 0.76 | 0.000% | 0.000% | 10.64% | 23.18% |
| **0.78** | **0.000%** | **0.026%** | **10.64%** | **23.18%** |
| 0.80 | 0.000% | 0.026% | 10.64% | 23.18% |
| 0.82 | 0.000% | 0.095% | 4.81% | 23.18% |
| 0.85 | 0.000% | 0.095% | 4.81% | 23.18% |

- **0.76 instead of 0.78** rescues three pairs of the form `Fiona Davies` against `Fiona Margaret
  Davies-Evans`, where the payer both left out a middle name and dropped half of a hyphenated surname
  (score 0.7647). On this data it costs nothing in false close. The evidence is three synthetic pairs.
- **0.82 instead of 0.78** halves false close, because business names with an extra word such as
  `Quantum Construction Verification` against `Quantum Construction` (score 0.80) become `NO_MATCH`. It
  costs 0.095% FRR, because `Amelia Jones` against `Amelia Smith-Jones` (0.8125) also becomes
  `NO_MATCH`.

Neither direction is better in general. It depends on whether you would rather warn on a half-written
double-barrelled surname or stay silent on a padded business name. **Recommendation: keep 0.78 until
real data says otherwise.**

### 4. Where the false-close rate comes from

A `CLOSE_MATCH` can disclose the registered name, so a different entity returning `CLOSE_MATCH` is a
disclosure risk. The overall 10.64% is dominated by two business categories:

| Different-entity category | Pairs | Returned `CLOSE_MATCH` |
|---|---|---|
| Different legal form (`Acme Ltd` vs `Acme PLC`) | 207 | 100% |
| Suffix stuffing (`Acme Ltd` typed as `Acme Support Ltd`) | 537 | 74.3% |
| Different first name, same surname | 1,436 | 0.70% |
| Different surname, same first name | 1,447 | 0.07% |
| Unrelated person, different name, different descriptor | 2,173 | 0.00% |

For **personal** names the false-close rate is about 0.26% (11 of 4,221 pairs), nearly all of it
look-alike given names such as `Hanna` and `Anna`. Business names are public record, so disclosing one
is far less sensitive. If your policy is stricter, set the business disclosure switch in
`DisclosurePolicy` to false, or remove the cap that returns `CLOSE_MATCH` for a different legal form.

### 5. Score distribution

Raw scores (not clamped to the outcome band), as a share of each group:

| Score band | Same entity | Different entity |
|---|---|---|
| 1.00 | 75.4% | none (about 3.6% at 0.95 to 1.0, all `Ltd` vs `PLC`, capped by `LEGAL_FORM_MISMATCH`) |
| 0.90 to 0.95 | 19.8% | 0.17% |
| 0.85 to 0.90 | 1.7% | 1.1% |
| 0.75 to 0.85 | 0.1% | 6.3% |
| 0.65 to 0.75 | 0.0% | 3.5% |
| below 0.65 | 0.0% | about 85% |

Same-entity and different-entity scores overlap only between 0.75 and 0.90, and almost all the overlap
is business names with extra words. The scores take few distinct values because the weights are
discrete, so the bands are lumpy. A threshold anywhere inside a gap behaves identically; do not read
precision into 0.92 versus 0.93.

## What is not covered

- **Real data.** Everything above uses synthetic pairs that reflect the cases the project thought of.
- **Weights.** The word weights (first name 1.5, surname 2.0, middle name 0.5, hyphenated parts 1.5)
  were not tuned. They were set by reasoning and are exercised only indirectly.
- **Cultural coverage.** Nicknames are British; other naming traditions have no nickname data and the
  origin table in the accuracy report is therefore weak evidence of fairness.
- **Phonetic matching** is not implemented.

## Decisions for the product owner

1. Keep the defaults 0.92 and 0.78, or move the close threshold (0.76 or 0.82) based on which mistake
   matters more.
2. Should a different legal form (`Ltd` vs `PLC`) be `CLOSE_MATCH` (today) or `NO_MATCH`?
3. Should an extra word on the payer's side of a business name (`Acme Support Ltd`) be
   `CLOSE_MATCH` (today, for short names such as `Quantum Construction Verification`) or `NO_MATCH`?
4. Should the registered name be disclosed on `CLOSE_MATCH` for business accounts?

## Next

Repeat the runs on a labelled sample from a real institution, for example confirmed payments and
reported fraud, using the testkit's CSV format. Compare personal-name false close and FRR first, since
those carry the customer impact.
