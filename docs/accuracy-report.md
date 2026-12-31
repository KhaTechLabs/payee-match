# Accuracy report v1: UK matching

Engine and rule pack `uk@0.1.0`, library `0.1.0-SNAPSHOT`; all figures re-measured on 2026-12-31 with
`uk@0.2.0` (finding 7). Date: 2026-12-16, re-measured on 2026-12-23 (finding 6). Default thresholds:
match 0.92, close match 0.78.

This report replaces the first pass on synthetic data
([calibration-uk-0.1.md](calibration-uk-0.1.md)), whose findings on thresholds and false close it
updates. Each release gets a new version of this report.

## Read this first

- **What the figures are.** How often the engine gives the answer a pair is labelled with, on three
  datasets. None of them is a sample of real payments, so none of them is real-world accuracy.
- **What is new.** Real company names from the Companies House register. For different companies
  the labels are true by construction, so the false acceptance figure on them is real evidence, not
  just a regression signal.
- **What it is still missing.** Real personal names, and outcomes from real payments. Personal-name
  results come only from synthetic and hand-written data.

## Datasets

| Dataset | Pairs | Names | Labels |
|---|---|---|---|
| Synthetic, seed 42 | 20,000 | Written by the project; 70% personal, 30% business | From the variation applied |
| Golden | 98 | Made up; personal and business | Chosen pair by pair; no known gaps left |
| Companies House | 97,793 | 50,000 live company names, snapshot of 23 December 2026 | Different companies: true by construction. Same company: from the variation applied |

On Companies House names, 14 different-company pairs were left out because their names are the same
once legal forms and common words (`UK`, `GROUP`, `HOLDINGS`) are ignored. Such companies are often
in one group, so the right answer is unclear.

## Results

Account types as labelled. Forcing `UNKNOWN` on the synthetic data raises friction to 24.64%, because a
left-out middle name is then a close match; its other figures are the same. On Companies House names
`UNKNOWN` gives the same figures to within 0.01 points.

| Metric | Synthetic | Golden (all 98) | Companies House | Gate |
|---|---|---|---|---|
| False acceptance: different entity or spoof returned `MATCH` | 0.00% | 0.00% | 0.00% | < 0.1% |
| False rejection: same entity returned `NO_MATCH` | 0.03% | 0.00% | 0.02% | < 1.5% |
| Spoof leak: spoof not returned `NO_MATCH` | 0.00% | 0.00% | 0.00% | 0% |
| Trivial miss: trivial difference not returned `MATCH` | 0.00% | 0.00% | 0.02% | < 1% |
| False close: different entity returned `CLOSE_MATCH` | 10.64% | 21.05% | 0.06% | reported |
| Friction: same entity, not a clean `MATCH` | 23.18% | 42.86% | 14.71% | reported |

Every gate passes:
- **Synthetic:** gated in every build.
- **Golden:** gated in every build. Its three last known gaps are closed (finding 6).
- **Companies House:** gated when a sample is supplied (see [Reproduce](#reproduce)).

The golden set is small and full of hard cases on purpose, so its rates are not comparable with the
others.

### Companies House, by category

| Category | Pairs | `MATCH` | `CLOSE_MATCH` | `NO_MATCH` | Broke expectation |
|---|---|---|---|---|---|
| Unrelated company | 26,761 | 0.00% | 0.00% | 100.00% | 0.00% |
| Shares its first word | 9,541 | 0.00% | 0.24% | 99.76% | 0.00% |
| Spoof | 7,532 | 0.00% | 0.00% | 100.00% | 0.00% |
| Case | 10,771 | 100.00% | 0.00% | 0.00% | 0.00% |
| Spacing | 10,798 | 100.00% | 0.00% | 0.00% | 0.00% |
| Legal form written differently | 10,396 | 100.00% | 0.00% | 0.00% | 0.00% |
| Legal form left out | 10,513 | 99.90% | 0.06% | 0.04% | 0.10% |
| Leading "The" left out | 232 | 100.00% | 0.00% | 0.00% | 0.00% |
| `&` and "and" | 569 | 100.00% | 0.00% | 0.00% | 0.00% |
| One typo | 8,881 | 11.47% | 88.53% | 0.00% | 0.00% |
| Punctuation left out | 907 | 92.72% | 6.28% | 0.99% | 0.99% |
| Abbreviation | 892 | 100.00% | 0.00% | 0.00% | 0.00% |

On the first run, before the fixes in findings 4 and 5, false rejection was 1.28% and friction
17.38%. Typos were 2.50% rejected, punctuation 18.85% and abbreviations 35.48%.

## Findings

### 1. Spoofs against names held in capitals got through (fixed)

Many institutions hold names in capitals. On the first run against real company names, **36% of
spoofs were not caught** (they were `CLOSE_MATCH`, and two were `MATCH`). The synthetic data, written in
mixed case, never showed it. There were three causes, all fixed in this release:

- **Capital I.** A capital I was always read as an imitation of l, as in `BarcIays`. But in
  `IMPERIAL`, held in capitals, it is the letter i, so the registered name no longer looked like
  a spoof of it with a Cyrillic a. A capital I now matches either i or l, letter by letter, so one word can
  hold both (`ImperiaI` against `IMPERIAL`).
- **Repeated words.** In `Davies & Davies` with a Cyrillic a in the first `Davies`, the genuine second one hid the spoof. Words
  are now paired one to one before look-alikes are checked.
- **"t/a" names typed in full.** When the payer typed `A t/a B`, a look-alike in one half was missed
  if the other half matched. A look-alike in either half now decides the result.

After the fix, all 7,582 Companies House spoofs (16 December sample; 7,532 of 23 December) and every golden spoof return `NO_MATCH`. The
synthetic figures did not change. Each cause has a regression test in the core module and in the
golden set.

### 2. Thresholds: the defaults hold on real company names

| Match threshold | FAR | FRR | False close | Friction |
|---|---|---|---|---|
| 0.84 | 0.000% | 0.111% | 0.06% | 14.73% |
| 0.88 | 0.000% | 0.111% | 0.06% | 14.73% |
| **0.92** | **0.000%** | **0.111%** | **0.06%** | **14.73%** |
| 0.96 | 0.000% | 0.111% | 0.06% | 14.73% |

| Close threshold | FAR | FRR | False close | Friction |
|---|---|---|---|---|
| 0.70 | 0.000% | 0.091% | 0.15% | 14.73% |
| 0.76 | 0.000% | 0.109% | 0.08% | 14.73% |
| **0.78** | **0.000%** | **0.111%** | **0.06%** | **14.73%** |
| 0.82 | 0.000% | 0.124% | 0.00% | 14.73% |

- **Match threshold:** no false acceptance anywhere from 0.84 up, so 0.92 keeps a wide margin, as
  on synthetic data.
- **Close threshold:** on the first run, raising it to 0.82 would have pushed false rejection to
  2.1%, above the gate. After the fixes it would cost only 0.013 points of false rejection and
  remove false close on company names. The threshold is shared with personal names, which this
  dataset does not cover, so **keep 0.92 and 0.78 for now** and revisit 0.82 with real personal
  name data.

### 3. False close is far lower on real names than the synthetic data suggested

Synthetic data gave 10.64% false close, mostly from made-up business pairs built to share words
(`Acme Ltd` against `Acme PLC`, or an extra word such as `Acme Support Ltd`). Real different
companies return `CLOSE_MATCH` only 0.06% of the time, and 0.21% when they share their first word.
The disclosure risk of a close match on business names is therefore much smaller than the
calibration report feared.

### 4. Abbreviations the rule pack did not know (fixed)

On the first run a third of abbreviated names were rejected. The abbreviation was one the UK rule
pack did not list, such as `Props` (Properties), `Devs` (Developments) or `Eng` (Engineering), or
`Community Interest Co` for the legal form.

**Fixed in this release:** `abbreviations.csv` now lists common business abbreviations that have
one clear meaning in company names (`props`, `devs`, `eng`, `mfg`, `maint`, `comms`, `telecoms`,
`labs`, `pharma`, `dept`, `mech`, `enviro`, `natl`, `govt`), and `legal-forms.csv` accepts
`Community Interest Co` and `Public Limited Co`. Ambiguous ones (`Dev`, also a given name; `Ent`,
`Elec`, `Fin`) are left out on purpose. Abbreviations apply to business names only.

Read the new 0% with care: the variations in this test come from a short list written by the
project, and the rule pack now covers that list. The figure shows the listed abbreviations work. It
does not show that every abbreviation a payer might type is known.

### 5. Dotted initials and typos in the legal form (fixed)

- **Dotted initials.** `ABC Cleaning Ltd` against `A.B.C. Cleaning Ltd` was `NO_MATCH`: the dotted
  form became three one-letter words. In a business name, a run of two or more one-letter words is
  now read as one word, so `A.B.C.`, `A B C` and `ABC` are the same, and dotted legal forms such as
  `L.L.P.` and `C.I.C.` are recognised. Personal names keep their initials apart (`J R Smith` has
  two initials). A look-alike letter in the initials is still caught.
- **Typos in the legal form.** A typo in the legal-form word (`Limietd`, `Linited`) stopped it being
  recognised, so it counted as an unmatched extra word. A legal-form word of five or more letters is
  now recognised within one edit, plain letters only, so a look-alike letter is not passed off as a
  typo. Short forms (`LTD`, `LLP`, `LLC`) must be exact, because one edit turns them into another
  form. A typo in the legal form gives `MATCH` with `SUFFIX_NORMALIZED`, as leaving the legal form
  out does: it says nothing about who the payee is. This is why 11% of the typo pairs are now
  `MATCH`.

Punctuation left out is still 6.72% rejected. The remaining cases have a dot inside a word
(`EASIBUILD.COM`, `RADEV.IO`, `E.GILMORE`, `R.D.SHARP`) typed without it. Reading such names with all
separators removed is a possible next step.

Recognising dotted legal forms also means 225 more different-company pairs now report
`LEGAL_FORM_MISMATCH` (for example a `C.I.C.` against a `Ltd`). All of them are `NO_MATCH`, as
before.

### 6. Saint, ordinals and an Irish spelling (fixed in the rule pack)

The golden set's last three gaps are closed with data, not code:
- `St` is read as `Saint` (`abbreviations.csv`). `Street` is not listed, so `St` is never read as
  `Street`.
- `1st`, `2nd` and `3rd` are read as `first`, `second` and `third` (`abbreviations.csv`).
- `Siobhan`, `Shivaun`, `Shevaun` and `Sioban` are one nickname group (`nicknames.csv`).

`St Mary's Church` against `Saint Mary's Church` and `1st Choice Builders Ltd` against `First Choice
Builders Ltd` are now `MATCH` with `ABBREVIATION_EXPANDED`, as `Tech` and `Technologies` are (the EPC
preset makes them `CLOSE_MATCH`). `Siobhan Murphy` against `Shivaun Murphy` is a `CLOSE_MATCH` with
`NICKNAME_MATCH`. This changes UK answers on purpose: the UK answer snapshot differs in 6 pairs (the
3 golden pairs, and 3 synthetic pairs written `Sioban` for `Siobhan`, which were `CLOSE_MATCH` by edit
distance and still are, now with the reason `NICKNAME_MATCH`). No other answer changed. Golden false
rejection fell from 5.66% to 0.00% and friction from 37.74% to 33.96%.

`Siobhan` is one of many Gaelic names whose spelling gives little hint of the sound; only the cases
named here are covered.

The Companies House sample was measured again on the 23 December snapshot (97,793 pairs). Run with
the rule pack as it was before this change and as it is now, not one pair changes outcome or reason
code, so the small shifts in the Companies House figures (trivial miss 0.01% to 0.02%, friction 14.73%
to 14.71%) come from the newer snapshot, not from the new entries. All gates pass.

### 7. Compared with 0.1.0 on the same names (fewer false rejections)

The 97,793 Companies House pairs of the 23 December sample were run with the 0.1.0 code and with the code
of 31 December. 48 outcomes changed, all the same way whether the type was `BUSINESS` or `UNKNOWN`: names
with punctuation left out, such as a web address written as one word, went from `NO_MATCH` to
`CLOSE_MATCH`, because split and joined words are now recognised. False rejection fell from 0.11% to
0.02%. No pair of different companies came closer.

## Known gaps in the golden set

None. Names written split on one side and joined on the other (`Abdul Rahman` / `Abdulrahman`) were
`NO_MATCH` until December 2026. No dataset tested them, so earlier figures did not show it. They are now a
close match, with golden cases and a test by naming tradition (`SplitNamesAccuracyTest`). A split name that also
has a typo is still `NO_MATCH`. On Companies House names see finding 7.

The three that were left (`Siobhan`/`Shivaun`, `St`/`Saint`, `1st`/`First`) are closed (finding 6).

`ABC Cleaning Ltd` against `A.B.C. Cleaning Ltd` was a known gap and is now `MATCH` (finding 5).
One expected gap turned out not to be one: `Mohammed Khan` against `Muhammad Khan` is already a
close match, by edit distance.

## Reason codes

`MIDDLE_NAME_OMITTED` was reported on some `NO_MATCH` results between unrelated personal names, and
on spoofs, where a middle word was unmatched because nothing lined up. It is now reported only when
every typed word was matched and the registered first name and surname were matched too. Otherwise
the word is reported as `TOKENS_UNMATCHED`. Outcomes and scores did not change: the UK answer
snapshot shows 1,216 answers whose reason codes changed in this way, and no other change.

## What is not covered

- **Real personal names.** There is no public list of real personal name pairs with true labels. The
  personal figures come from project-written names, so the origin (fairness) view says little.
- **Real outcomes.** Confirmed payments and reported fraud are the best evidence, and only an
  institution has them. See recipe C in the [testkit README](../payee-match-testkit/README.md).
- **Same-entity labels.** On company names these still come from variations the project chose. Real
  payers make other mistakes as well.

## Reproduce

```bash
mvn -DskipTests install
# Synthetic and golden gates (every build):
mvn -pl payee-match-testkit verify

# Companies House: download BasicCompanyDataAsOneFile-2026-12-23.zip from
# https://download.companieshouse.gov.uk/en_output.html
CP="payee-match-core/target/classes;payee-match-testkit/target/classes"
java -cp "$CP" com.khatechlabs.payeematch.testkit.CompanyNamesSampler \
  BasicCompanyDataAsOneFile-2026-12-23.zip company-names.txt 50000
mvn -pl payee-match-testkit verify -Daccuracy.companies=$PWD/company-names.txt
```

(Use `:` instead of `;` in the classpath on Linux and macOS.) The Companies House report is written
to `payee-match-testkit/target/accuracy/` without any names. A later snapshot gives a slightly
different sample, because companies leave and join the register.

Source of company names: Companies House, Free Company Data Product. Companies House places no
rules on how register information is used. The sample is not included in the repository.
