# payee-match-testkit

Measures how accurate the `payee-match-core` engine is on a labelled dataset, and fails the build
when accuracy gets worse. It is **dataset-agnostic**: the same runner works on the bundled
synthetic data, on your own CSV file, or on a dataset you plug in from Java.

> **Read this first.** The bundled synthetic data is written by the project, and its labels come
> from the mutation rules that generate each pair, not from human review. Passing the gates on it
> shows the engine handles those mutation types. It does **not** prove real-world accuracy. For
> that, run your own labelled data (see [Recipes](#recipes-for-different-kinds-of-data)).

## What is in here

| Part | Purpose |
|---|---|
| `LabeledPair`, `Expectation`, `PairDataset` | The data model: a pair of names plus what the right answer is |
| `SyntheticDataset` | Seeded generator of labelled pairs from small bundled name lists |
| `GoldenDataset` | Hand-written cases, each labelled pair by pair, including known gaps |
| `CompanyNamesSampler` / `CompanyNameDataset` | Reproducible sample of real company names from the Companies House register, and labelled pairs built from it |
| `EuSyntheticDataset` | Seeded generator of EU pairs: personal names of 12 countries and EU business names, labelled after the EPC matching recommendations |
| `GleifNamesSampler` / `GleifNameDataset` | Reproducible sample of real EU and EEA entity names from the GLEIF LEI register, and labelled pairs built from it, including real cross-script pairs |
| `CsvPairDataset` | Reads and writes any dataset as CSV |
| `AccuracyRunner` / `AccuracyReport` | Runs a matcher over a dataset and computes the metrics |
| `Gates` | Pass/fail limits, plus a per-category regression check against a stored baseline |
| `OutcomeSnapshot` | Records a matcher's exact answers to fixed pairs and lists every answer that later changes |
| `ThresholdSweep` | Shows how false acceptance and rejection move with the match threshold |
| `AccuracyCli` | Command line runner for any CSV or synthetic dataset |

The bundled name lists are in `src/main/resources/payeematch/testkit/corpora/`. Each file states
its source: authored by the project from general knowledge, not derived from any third-party
dataset or real customers.

## The metrics

Every pair carries an **expectation**:

| Expectation | Meaning | Counted as a failure when the engine returns |
|---|---|---|
| `MATCH_REQUIRED` | Same entity, trivial difference (case, spacing, title, `Ltd`/`Limited`) | anything but `MATCH` |
| `MATCH_OR_CLOSE` | Same entity, real variation (typo, initial, nickname, word order) | `NO_MATCH` |
| `NEVER_MATCH` | Different entities | `MATCH` (`CLOSE_MATCH` and `NO_MATCH` are acceptable) |
| `NO_MATCH_REQUIRED` | Spoof or impersonation | anything but `NO_MATCH` |

From those the report derives:

| Metric | Definition | Default gate |
|---|---|---|
| **FAR** (false acceptance) | share of `NEVER_MATCH` and spoof pairs returned as `MATCH` | < 0.1% |
| **FRR** (false rejection) | share of same-entity pairs returned as `NO_MATCH` | < 1.5% |
| **False close** | share of `NEVER_MATCH` pairs returned as `CLOSE_MATCH` (a close match can disclose the registered name) | reported only |
| **Spoof leak** | share of spoof pairs not returned as `NO_MATCH` | 0% |
| **Trivial miss** | share of trivial-difference pairs not returned as `MATCH` | < 1% |
| **Friction** | share of same-entity pairs that were not a clean `MATCH` (a warning or a rejection) | reported only |
| **Origin FRR gap** | largest gap between one origin group's FRR and the overall FRR | reported only |
| **Empty reason codes** | results with no explanation | must be 0 |

Friction is high by design: initials, typos and word-order changes are meant to return
`CLOSE_MATCH`. Judge it against the thresholds you chose, not against zero.

## Quick start

### 1. The built-in gate test (synthetic data)

From the repository root:

```bash
mvn -pl payee-match-testkit -am verify
```

This runs 20,000 synthetic pairs in two modes (account types as labelled, and forced `UNKNOWN`),
enforces the gates, and writes to `payee-match-testkit/target/accuracy/`:

- `synthetic-seed42-n20000.csv` - every generated pair, so you can read exactly what is tested
- `synthetic-seed42-n20000-labelled.md` and `...-unknown.md` - the reports

For a heavier run, for example 100,000 pairs:

```bash
mvn -pl payee-match-testkit -am verify -Daccuracy.pairs=100000
```

The stored baseline is only compared when the run uses the default 20,000 pairs.

The same build also checks the **golden cases** (`src/main/resources/payeematch/testkit/golden/`):
about 90 hand-written pairs, each labelled with the answer a careful reviewer would give, not the
answer the engine gives today. Every case must be met, except those whose category starts with
`gap-`. Those are known weaknesses, such as `St` against `Saint` or a phonetic spelling. They are
listed in `target/accuracy/golden-uk.md` as "still open" or "now met", so a fix shows up as
progress. To add a case after a complaint, add a row; if the engine fails it and the label is right,
give it a `gap-` category until the engine is fixed.

`GoldenDataset.eu()` holds about 100 such pairs for EU and other SEPA countries: German, French,
Dutch, Spanish, Italian, Polish, Czech, Hungarian, Bulgarian, Greek and Nordic names and legal
forms, joint accounts, transliterated names and lookalike spoofs. They are labelled following the
EPC matching recommendations and run with the `eu` rule pack and
`MatchConfig.epcRecommendations()`; the results are in `target/accuracy/golden-eu.md`. The origin
column holds the language group of each personal name.

### EU synthetic data

`EuSyntheticDataset` generates EU pairs the same way: personal names following the naming tradition
of 12 countries (accents, umlauts, particles, Spanish double surnames) and EU business names with
their legal forms. The variations are labelled as the EPC matching recommendations describe them:
umlauts written as two letters and the full name of one joint holder must match; a typo, an
initial, a nickname, word order and a surname given alone may be close. `EuAccuracyTest` gates it
in every build with the `eu` pack and `MatchConfig.epcRecommendations()`, and writes
`target/accuracy/synthetic-eu-seed42-n20000.md`. The name lists are in `corpora/eu-*.txt`.

### Real company names (Companies House)

The register's free snapshot holds about 5.5 million live company names. Draw a sample once, then
run the gates on it:

```bash
# Download BasicCompanyDataAsOneFile-YYYY-MM-DD.zip (about 470 MB) from
# https://download.companieshouse.gov.uk/en_output.html, then:
java -cp "$CP" com.khatechlabs.payeematch.testkit.CompanyNamesSampler \
  BasicCompanyDataAsOneFile-2026-12-16.zip company-names.txt 50000

mvn -pl payee-match-testkit -am verify -Daccuracy.companies=$PWD/company-names.txt
```

The sample keeps the companies whose company number has the lowest SHA-256 hash, so the same
snapshot always gives the same sample, and a later snapshot keeps every company still registered.
`CompanyNameDataset` builds two pairs per name:

- **Different entities**, labelled true by construction: two different registered companies, either
  unrelated or sharing their first distinctive word (`ACME TRADING` and `ACME LOGISTICS`). The
  register forbids two companies with the "same" name except within a group, so pairs that are equal
  once legal forms and common words such as `UK` or `GROUP` are ignored are left out as possibly
  related.
- **Same entity**, labelled by the variation applied, as with the synthetic data: case, spacing,
  legal form, a dropped "The", `&` and "and", dropped punctuation, abbreviations and one typo.
- **Spoofs**: one letter replaced with a look-alike (a Cyrillic letter, a digit, or a capital I for
  l).

The report for this dataset never includes names. The project does not commit the sample: Companies
House places no rules on how register information is used and asks to be credited, but whether to
keep real company names in a repository is your decision.

### Real EU entity names (GLEIF)

The GLEIF LEI register is published under CC0 1.0 and holds about 3.5 million legal entities, with
their legal names and, for names in Greek or Cyrillic, a Latin name. Draw a sample once, then run
the EU gates on it:

```bash
# Download the LEI-CDF golden copy CSV (about 490 MB); the latest file is listed at
# https://goldencopy.gleif.org/api/v2/golden-copies/publishes/latest (lei2, full_file, csv)
java -cp "$CP" com.khatechlabs.payeematch.testkit.GleifNamesSampler \
  20261217-1600-gleif-goldencopy-lei2-golden-copy.csv.zip gleif-names.tsv 2000

mvn -pl payee-match-testkit -am verify -Daccuracy.gleif=$PWD/gleif-names.tsv
```

The sampler keeps active entities of category `GENERAL` with a legal address in the EU or EEA, so
funds, branches and sole proprietors (whose name is a person's) are left out. Per country it keeps
the entities whose LEI has the lowest hash, so the same file always gives the same sample.
`GleifNameDataset` builds pairs as `CompanyNameDataset` does, within each country, with umlauts
written as two letters only where that is a convention. Names held in Greek or Cyrillic are paired
with the Latin name of the same record; those pairs are reported in a separate file and not gated,
because many Latin names are translations rather than transliterations. Names longer than the 140
characters a VoP request can carry are left out. The reports never include names.

### 2. The command line runner (any dataset)

Build once, then run the CLI. The testkit and core have no third-party runtime dependencies, so
the classpath is just the compiled output of three modules:

```bash
mvn -DskipTests package

# Classpath separator: ';' on Windows, ':' on Linux and macOS
CP="payee-match-core/target/classes;payee-match-rules-uk/target/classes;payee-match-testkit/target/classes"

java -cp "$CP" com.khatechlabs.payeematch.testkit.AccuracyCli \
  --dataset my-pairs.csv --pack uk --out reports
```

The recipes below reuse `$CP`.

Options:

| Option | Meaning |
|---|---|
| `--dataset FILE.csv` | Your labelled file (format below) |
| `--synthetic N` `[--seed S]` | Use the synthetic generator instead (default seed 42) |
| `--pack ID` | Rule pack on the classpath; default `uk` |
| `--type labelled` \| `unknown` | Use each pair's own account type (default), or force `UNKNOWN` for every pair |
| `--out DIR` | Where the Markdown report is written; default `target/accuracy` |
| `--examples` | Include names and failure samples in the report. **Off by default**, see [Privacy](#privacy-with-real-data) |
| `--sweep` | Also print a match-threshold and a close-threshold sweep (FAR, FRR, false close, friction) |
| `--gates` | Exit with status 1 if any gate fails, so CI can stop on it |

The CLI applies the default gates without a baseline. Once the engine is published, use its jars
instead of `target/classes` in the classpath.

## Dataset format

CSV with a header row. Fields are comma separated; quote any field containing a comma, quote or
leading or trailing space, and double any quote inside a quoted field. One record per line.

```csv
id,submitted,registered,type,country,expectation,category,origin,source
1,"J. Smith","John Smith",PERSONAL,GB,MATCH_OR_CLOSE,initial,BRITISH_IRISH,bank-sample
2,"Acme Ltd","ACME LIMITED",BUSINESS,GB,MATCH_REQUIRED,legal-form,BUSINESS,bank-sample
3,"David Jones","Daniel Jones",PERSONAL,GB,NEVER_MATCH,different-person,BRITISH_IRISH,bank-sample
4,"BarcIays","Barclays Bank PLC",BUSINESS,GB,NO_MATCH_REQUIRED,spoof,BUSINESS,bank-sample
```

| Column | Required | Notes |
|---|---|---|
| `submitted` | yes | The name the payer typed |
| `registered` | yes | The name the bank holds. May embed a trading name (`A t/a B`) or joint holders (`A & B`) |
| `expectation` | yes | One of the four values above |
| `type` | no | `PERSONAL`, `BUSINESS` or `UNKNOWN`; blank means `UNKNOWN` |
| `country` | no | ISO code that selects the rule pack; blank means `GB` |
| `id` | no | Defaults to the row number |
| `category` | no | Free text. The report groups results by it, so name your scenarios |
| `origin` | no | Free text group label (for example naming tradition or region). Drives the fairness table |
| `source` | no | Where the pair came from, for your own traceability |

## Recipes for different kinds of data

### A. Synthetic data of a different size or seed

```bash
java -cp "$CP" com.khatechlabs.payeematch.testkit.AccuracyCli --synthetic 100000 --seed 7 --gates
```

Different seeds give different pairs from the same name lists. Useful for catching an engine change
that only breaks on rare combinations.

### B. Your own hand-curated cases

Write the cases you care about in the CSV format and run the CLI. This is the best way to add a
regression case after a customer complaint: add the pair, confirm it fails, fix the engine, confirm
it passes.

### C. Outcomes from a bank's own history (the most valuable)

Pairs where the right answer is known from what happened next:

- payer saw a close match, **confirmed** the payment, and it was not later disputed: same entity,
  `MATCH_OR_CLOSE`
- payment was **reported as fraud or misdirected**: different entity, `NEVER_MATCH`
- confirmed lookalike or impersonation attempts: `NO_MATCH_REQUIRED`

Run it on your side, keep the file outside the repository, and leave `--examples` off. If you can
share only aggregate numbers (the Markdown report without examples), that is enough to compare
engine versions. Use the same file for every version so changes are comparable.

### D. Public datasets (after you have downloaded and approved them)

The testkit does not download anything. If you convert a public dataset to the CSV format, be
careful that **the label is true**:

| Source | Safe use | Careful |
|---|---|---|
| Companies House free snapshot (company names, previous names) | Built in: see [Real company names](#real-company-names-companies-house). Unrelated and shared-word company pairs as `NEVER_MATCH`, variations as `MATCH_OR_CLOSE` | A company's *previous name* is often a rename to a completely different name. Only label it `MATCH_OR_CLOSE` after filtering to pairs that are textually similar, otherwise you are asserting the engine should match unrelated names |
| GLEIF LEI golden copy (CC0) | Built in: see [Real EU entity names](#real-eu-entity-names-gleif). Different entities of one country as `NEVER_MATCH`, variations as labelled, the record's own Latin name for a Greek or Cyrillic legal name as `MATCH_OR_CLOSE` | Entities of one group often share a name; leave out pairs that are equal once legal forms and common words are ignored |
| ONS baby names, US Census surnames | Realistic given-name and surname frequency to feed your own generator | These are name lists, not pairs. They carry no labels by themselves |
| Wikidata aliases (CC0) | Alias of the same person as `MATCH_OR_CLOSE` | Aliases can be unrelated (pen names, other-script names). Filter to Latin-script aliases for the UK engine |

Do not use sanctions lists with non-commercial licences, or officer and beneficial-owner data
about real individuals, as test data.

### E. Scheme conformance cases

If you are a licensed Pay.UK or EPC participant, convert the cases in your own scheme test
documentation yourself and keep them in your private repository. The project never includes
restricted scheme material.

### F. A different rule pack or country

`--pack` selects a pack on the classpath and `country` in each row selects which pack handles that
row (a pack declares its countries in `pack.properties`). Phase 1 ships only `uk`; rows with another
country use the generic pack (no honorifics, legal forms or nicknames) until an EU pack exists.

### G. Plug in a source from Java

Implement `PairDataset` to read from a database, a Parquet file or any other store:

```java
class MyDataset implements PairDataset {
  public String name() { return "my-bank-2026-q4"; }
  public String provenance() { return "Reviewed disputes export, Q4 2026"; }
  public List<LabeledPair> pairs() { /* build the list */ }
}

PayeeMatcher matcher = PayeeMatcher.builder()
    .rulePack(RulePack.classpath("uk"))
    .build();
AccuracyReport report = AccuracyRunner.run(matcher, new MyDataset(), null);

System.out.println(report.toMarkdown(false));        // false: no names in the report
List<String> problems = Gates.defaults().check(report, null);
```

Use your own limits with `new Gates(maxFar, maxFrr, maxSpoofLeak, maxTrivialMiss, maxOriginFrrGap,
regressionTolerance, maxFalseClose)`. Set `maxOriginFrrGap` or `maxFalseClose` to a number such as `0.02` to enforce the fairness
or false-close check; the default `Double.POSITIVE_INFINITY` only reports them.

## Tuning thresholds

The match and close-match thresholds (defaults 0.92 and 0.78) are starting points. To see the
trade-off on your data:

```java
String table = ThresholdSweep.run(
    cfg -> PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).config(cfg).build(),
    dataset, /* closeThreshold */ 0.78, 0.88, 0.90, 0.92, 0.94, 0.96);
System.out.println(table);   // FAR, FRR and friction per match threshold
```

Raising the match threshold lowers FAR and raises friction. Pick the point your risk owners accept,
set it in `MatchConfig`, and record the decision with the report.

## Regression baseline

`AccuracyGateTest` compares each category's failure rate with
`src/test/resources/baselines/uk-synthetic-labelled.properties` and fails if any category is worse
than its baseline by more than 0.5 percentage points. After an **intended** accuracy change,
rewrite the baseline and review the diff before committing:

```bash
mvn -pl payee-match-testkit -am verify -Daccuracy.updateBaseline=src/test/resources/baselines/uk-synthetic-labelled.properties
```

The path is relative to the `payee-match-testkit` directory. For your own datasets, keep a baseline
per dataset the same way, or compare report files between releases.

## Answer snapshot

The baseline above checks rates, so a single pair that changes its answer can hide inside the
0.5-point allowance. `UkOutcomeSnapshotTest` checks every answer instead. It pins the UK engine's
exact answer (outcome, score, reason codes and disclosed name, with the labelled account type and
with `UNKNOWN`) to the golden cases and the 20,000 synthetic pairs of seed 42, stored in
`src/test/resources/snapshots/uk-outcomes.tsv`. Any difference fails the build and is listed pair
by pair in `target/snapshot/uk-outcomes-diff.txt`, for example:

```text
S13 [BUSINESS] Atlas Assoc Limited | Atlas Associates Limited
    was: MATCH 1.0000 ABBREVIATION_EXPANDED
    now: NO_MATCH 0.5000 TOKENS_UNMATCHED,BELOW_THRESHOLD
```

The file holds its own inputs, so it keeps working when the generators change. After an
**intended** change to UK answers, regenerate it and review the diff before committing:

```bash
mvn -pl payee-match-testkit test -Dtest=UkOutcomeSnapshotTest -Dsnapshot.update=true
```

`OutcomeSnapshot` is public, so you can pin your own configuration the same way: record your
labelled pairs once with `OutcomeSnapshot.record(matcher, pairs).write(file, header)`, and in a
test fail when `OutcomeSnapshot.read(file).compare(matcher)` is not empty.

## Privacy with real data

- Leave `--examples` off (the default) and `toMarkdown(false)`. The report then contains only
  counts and rates, no names.
- Keep real datasets and any report built with examples outside the repository and out of CI logs.
- Real payee names are personal data. Check your own data-protection rules before copying them
  anywhere, including to a laptop.

## Limitations

- Synthetic labels are rule-derived. Several mutation types mirror behaviour the engine was
  designed for, so a perfect score on them is expected and not impressive.
- Name lists are small and authored in one cultural frame; only British nicknames are modelled, so
  the origin table says little about fairness across naming traditions.
- Phase 1 covers Latin-script UK matching only. Cross-script (Greek, Cyrillic) and German `ue`/`ü`
  equivalence belong to the EU rule pack and are not tested here.
- Gates catch regressions on the data you give them. A new kind of real-world name variation that is
  not in the data will not be caught.
