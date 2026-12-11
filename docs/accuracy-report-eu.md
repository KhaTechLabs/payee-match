# Accuracy report v1: EU matching

Rule pack `eu@0.1.0` (which extends `uk`), library `0.1.0-SNAPSHOT`. Date: 2026-12-17; findings 11
and 12 and the golden figures updated on 2026-12-18.
Configuration: `MatchConfig.epcRecommendations()`, which keeps the default thresholds (match 0.92,
close match 0.78) and adds five policies:
- a trade name can match;
- the full name of one joint holder matches;
- a surname given alone is a close match;
- a name given without its second surname is a close match (new in this release, see finding 7);
- two business names that differ by a word are at most a close match (new in this release, see
  finding 2).

This is the first EU report. The [UK report](accuracy-report.md) covers the `uk` pack with the
default configuration, and its figures did not change: the UK answer snapshot (20,085 pairs) is the
same after every fix below.

## Read this first

- **What the figures are.** How often the engine gives the answer a pair is labelled with, on four
  datasets. None of them is a sample of real payments, so none of them is real-world accuracy.
- **What is new.** Real legal-entity names from all 30 EU and EEA countries, from the GLEIF LEI
  register. For different entities the labels are true by construction, so the false acceptance
  figure on them is real evidence. Names held in Greek or Cyrillic come with the Latin name in the
  same record, which gives real same-entity pairs across scripts.
- **What it is still missing.** Real personal names, and outcomes from real payments.
  Personal-name results come only from synthetic and hand-written data.

## Datasets

| Dataset | Pairs | Names | Labels |
|---|---|---|---|
| Synthetic EU, seed 42 | 20,000 | Written by the project for 12 countries; 70% personal, 30% business | From the variation applied, following the EPC recommendations |
| EU golden | 112 | Made up; personal and business, in about a dozen languages | Chosen pair by pair; no known gaps left |
| GLEIF, Latin script | 109,899 | 57,059 active entity names, 2,000 per country (fewer where the register has fewer), from the golden copy of 17 December 2026 | Different entities: true by construction. Same entity: from the variation applied |
| GLEIF, other scripts | 2,230 | Greek, Bulgarian and Cypriot entity names held in Greek or Cyrillic, with the ASCII name from the same record | Real: the same LEI record. Reported, not gated (see finding 6) |

Only active entities of category `GENERAL` are used: funds, branches and sole proprietors are
left out, so no person's name is used. 37 names longer than the 140 characters a VoP request can
carry were left out. 41 different-entity pairs were left out because the names are the same once
case, accents, punctuation, legal forms and common words are ignored. Such entities are often in
one group, so the right answer is unclear.

## Results

| Metric | Synthetic EU | EU golden (all 112) | GLEIF | Gate |
|---|---|---|---|---|
| False acceptance: different entity or spoof returned `MATCH` | 0.00% | 0.00% | 0.00% | < 0.1% |
| False rejection: same entity returned `NO_MATCH` | 0.35% | 0.00% | 0.16% | < 1.5% |
| Spoof leak: spoof not returned `NO_MATCH` | 0.00% | 0.00% | 0.00% | 0% |
| Trivial miss: trivial difference not returned `MATCH` | 0.00% | 0.00% | 0.11% | < 1% |
| False close: different entity returned `CLOSE_MATCH` | 11.60% | 33.33% | 0.39% | reported |
| Friction: same entity, not a clean `MATCH` | 37.76% | 26.32% | 41.36% | reported |

Every gate passes:
- **Synthetic EU:** gated in every build.
- **Golden:** gated in every build. The last known gap, `Mª José Pérez`, is fixed (finding 11).
  Golden friction rose from 21.59% because the new cases (abbreviated given names and gendered
  surnames) are close matches by design.
- **GLEIF:** gated when a sample is supplied (see [Reproduce](#reproduce)).

How to read some of the figures:
- **Friction on GLEIF.** It is high because 27% of its pairs carry one typo, and a typo is a close
  match by design.
- **False close on synthetic and golden.** It is high because both test a legal form of another kind
  on purpose (`GmbH` against `AG`), and a legal-form mismatch is a close match (finding 10).

### GLEIF, by category

| Category | Pairs | `MATCH` | `CLOSE_MATCH` | `NO_MATCH` | Broke expectation |
|---|---|---|---|---|---|
| Unrelated entity | 33,209 | 0.00% | 0.00% | 100.00% | 0.00% |
| Shares its first word | 5,539 | 0.00% | 2.74% | 97.26% | 0.00% |
| Spoof | 5,084 | 0.00% | 0.00% | 100.00% | 0.00% |
| Case | 12,818 | 100.00% | 0.00% | 0.00% | 0.00% |
| Spacing | 12,910 | 100.00% | 0.00% | 0.00% | 0.00% |
| Accents left out | 3,043 | 100.00% | 0.00% | 0.00% | 0.00% |
| Umlauts written as two letters | 398 | 99.50% | 0.00% | 0.50% | 0.50% |
| Legal form left out | 7,428 | 99.50% | 0.32% | 0.18% | 0.50% |
| One typo | 29,470 | 7.41% | 92.27% | 0.32% | 0.32% |

### Synthetic EU, by category

The variations of personal names where the engine falls short, or that the EPC recommendations
treat as a close match:

| Category | Pairs | `MATCH` | `CLOSE_MATCH` | `NO_MATCH` |
|---|---|---|---|---|
| Umlauts written as two letters | 241 | 100.00% | 0.00% | 0.00% |
| Full name of one joint holder | 932 | 100.00% | 0.00% | 0.00% |
| Surname alone | 531 | 0.00% | 99.25% | 0.75% |
| Initial for the first name | 569 | 0.00% | 100.00% | 0.00% |
| Word order | 555 | 0.00% | 100.00% | 0.00% |
| Nickname | 105 | 0.00% | 63.81% | 36.19% |
| Spanish second surname left out | 26 | 0.00% | 100.00% | 0.00% |

### Origin

On the synthetic data, false rejection of personal names is at most 1.38% for every country but
Hungary (1.83%, from nicknames the pack does not list, finding 8). Spain was at 3.68% before
finding 7 was fixed and is now 0%.

## Findings

### 1. A look-alike word in a Latin name got through (fixed)

The first run on GLEIF names returned `MATCH` for two spoofs. In both, the spoof replaced a whole
one-letter word: `Rent а Pin B.V.` with a Cyrillic а, and `... Montelera е di Premuda` with a
Cyrillic е. A word written wholly in Cyrillic is transliterated, so the а read as a Latin a and the
name matched.

A third spoof reached `CLOSE_MATCH`. A Cyrillic е was placed in a word of a Hungarian legal form,
which was then not recognised. The word was left with no counterpart to be compared with, so the
look-alike was never seen.

Both are fixed. A typed name is now treated as a spoof in either of these cases:
- one word mixes Latin with Greek or Cyrillic letters;
- the name has Latin words and also a Greek or Cyrillic word made only of letters that look like
  Latin ones.

A name written wholly in Cyrillic or Greek is still transliterated as before. All 5,084 GLEIF
spoofs now return `NO_MATCH`.

### 2. Business names that differ by a word matched (fixed in the EPC preset)

Five pairs of different entities returned `MATCH` because a long name hid one extra word:
- Croatian names such as `CAPTURIS d.o.o. za savjetovanje i usluge` against `CAPTURIS POSLOVANJA
  d.o.o. ...`, where the legal form is followed by the purpose of the company;
- a numbered fund series (`... FUND (ALMA) III DAC` against `... FUND (ALMA) DAC`);
- a Romanian association with one more word.

The engine already had a setting for this, `unmatchedBusinessWords`, which caps the outcome when one
business name has a word the other lacks. The EPC preset now sets it to `CLOSE_MATCH`: a name
that differs by a word is a close match, as the recommendations describe. On GLEIF this halved
false acceptance before the other fixes, and cost 0.02 points of friction and 0.03 points of trivial
miss. Synthetic and golden figures did not move. The UK defaults are unchanged.

### 3. A legal form in single letters was hidden by a one-character word (fixed)

Czech and Slovak names were rejected when their legal form was left out: `Exeter OAMP Hall 3`
against `Exeter OAMP Hall 3 s.r.o.`, `C & K` against `C & K, a.s.`, `H.N.P.` against `H.N.P. a.s.`.
A business name joins a run of one-letter words into one word, so that `A.B.C.` reads as `ABC`. Here
the run took in the `3`, the `K` or the initials as well, and became `3sro` or `HNPas`, which is
not a legal form.

A run that ends the name is now split before a legal form written in single letters, unless the
whole run is the legal form (`L.L.P.`).

### 4. Umlauts: mixed spellings and legal-form words (fixed)

- **Several umlauts in one word.** `Froevaenget` against the Danish `Frøvænget` was only a close
  match. The engine held one alternative spelling per word, which wrote ø as oe but æ as a. Words
  are now compared letter by letter, each umlaut and similar letter allowed either of its spellings
  (ä, æ as a or ae; ö, ø as o or oe; ü as u or ue; å as a or aa; ß as ss), so any mix is accepted.
- **Legal-form words.** `beschraenkter` was not recognised as part of `Gesellschaft mit
  beschränkter Haftung`, because rule packs hold their words folded (`beschrankter`). Legal-form
  words of five or more letters are now recognised with umlauts written out. Short forms must be
  exact, so `AEG` is not read as `AG`.

### 5. Legal forms the EU pack did not know (fixed)

Leaving out the legal form gave `NO_MATCH` or `CLOSE_MATCH` for:
- **Luxembourg:** `S.à r.l.`, the most common form there. Its letter group `àr` was not read as part
  of `sarl`.
- **Finland:** the two-language forms `Oy Ab`, `Oy Ltd` and `Oyj Abp`.
- **Germany and Austria:** `mbH` and `Gesellschaft m.b.H.` on their own, and `mbH & Co. KG`,
  `SE & Co. KG` and `UG (haftungsbeschränkt) & Co. KG`.
- **Greece:** the English forms Greek companies use for their Latin names, `P.C.`, `Single Member
  P.C.` and `Single Member S.A.`, and the Greek `Μονοπρόσωπη Ι.Κ.Ε.` and `Μονοπρόσωπη Α.Ε.`.

`legal-forms.csv` now lists them. Together with findings 3 and 4, these fixes took the
legal-form-dropped false rejection on GLEIF from 1.04% to 0.18%. Most of the rest are names that
hold a second legal form (`OLTAVS LTD OÜ`), where leaving out the last one leaves the other.

### 6. Greek, Bulgarian and Cypriot names: transliteration is not enough (guidance)

GLEIF records hold a Latin name for 2,230 of the sampled entities whose legal name is in Greek or
Cyrillic. The engine was given the native name as held and the Latin name as typed:

| Country | Latin name from | Pairs | `MATCH` | `CLOSE_MATCH` | `NO_MATCH` |
|---|---|---|---|---|---|
| Greece | the entity | 890 | 29.0% | 15.3% | 55.7% |
| Greece | GLEIF, automatic | 99 | 14.1% | 58.6% | 27.3% |
| Bulgaria | the entity | 764 | 28.1% | 21.7% | 50.1% |
| Bulgaria | GLEIF, automatic | 236 | 45.8% | 32.6% | 21.6% |
| Cyprus | the entity | 227 | 15.9% | 23.3% | 60.8% |

These pairs are not gated. Most of the rejected Latin names are not transliterations at all:
- **Translations:** `HIGH PRESSURE GROUP` for a Greek name meaning that.
- **Shortened names:** `MASSELOS SA` for a long Greek name that also lists the company's trade.
- **English brand names:** `IQ CAPITAL`, written in Bulgarian as `АЙ КЮ КАПИТАЛ`.

GLEIF's automatic Bulgarian transliteration also follows a scheme payers do not type, writing ъ as
`"` (`B"LGARIA`), so those figures say little about payers.

No transliteration can bridge a translation. A responding PSP in these countries should give the
matcher the entity's Latin name from its own records as a trading name. SEPA payments carry names in
Latin letters, so most banks hold one, and the LEI record has it too. With
`epcRecommendations()` a trading name can match. Transliteration itself works on the names it is
meant for: personal names, and company names whose Latin form spells out the Greek or Cyrillic one.
The golden set's transliteration cases all match.

### 7. A Spanish second surname left out was rejected (fixed in the EPC preset)

`María Rodríguez` against `María Rodríguez Gómez` was `NO_MATCH` (score 0.73). Spanish payers often
give only the first surname. In the synthetic data this was 26 pairs, all rejected, and golden
case E033 was a known gap. Leaving out the *first* surname (`María Gómez` against `María Rodríguez
Gómez`) already matched, because the first surname is read as a middle name.

A new setting, `secondSurnameOmittedIsCloseMatch`, makes a personal name that is the registered name
without its last word a `CLOSE_MATCH` with `SECOND_SURNAME_OMITTED`, provided at least two words are
left and each is the same as the registered word in its place (accents and case aside). The EPC
preset turns it on; the UK defaults leave it off, so UK answers are unchanged. All 26 synthetic pairs
and E033 are now close matches, and false acceptance and false close did not change.

It is a close match, not a match, for two reasons. The rule cannot tell a second surname from any
other last word (`Anna Maria` for Anna Maria Schmidt is also a close match). And the payer is then
shown the full name held, which settles whether the right person was meant.

### 8. Nicknames the pack does not list are rejected (by design)

36% of synthetic nickname pairs are `NO_MATCH`. The synthetic lists include pairs the EU pack does
not hold on purpose (`Enzo` for Vincenzo, `Kasia` for Katarzyna, `Erzsi` for Erzsébet), to show
that a nickname is only recognised when the pack knows it. A bank that sees such names should add
them to the pack.

### 9. A typo next to a capital I is read as a spoof (safe side)

0.32% of GLEIF typo pairs are rejected as spoofs: a swapped `IL` in a name held in capitals
(`SLICOM` against `SILCOM`) looks like a capital I standing in for an l. This is the safe side, a
false rejection rather than an acceptance, and it is the same rule that catches `ImperiaI`.

### 10. A legal form of another kind is a close match (by design)

`Alpenblick Bau GmbH` against `Alpenblick Bau AG` is `CLOSE_MATCH` with `LEGAL_FORM_MISMATCH`, as in
the UK. Almost all the false close on the synthetic data (11.60%) comes from these pairs. On real
names, different entities return a close match only 0.39% of the time, mostly because they share
their first word. Banks that want such pairs to be `NO_MATCH` can set `legalFormMismatch`.

### 11. A given name abbreviated with the ordinal sign was rejected (fixed)

`Mª José Pérez` against `María José Pérez` was `NO_MATCH`. Spanish and Portuguese write María as
`Mª` or `M.ª`, with the feminine ordinal sign. Unicode compatibility turns the sign into the letter
a, so `Mª` was read as the word `Ma`, which matches nothing. The engine now reads the sign after a
letter as the full stop of an abbreviation, so `Mª`, `M.ª` and `Mª.` are the initial M: a
`CLOSE_MATCH` with `INITIAL_EXPANSION`. After a digit (`1ª`) it is still the letter a. Golden cases
E036 and E071 are close matches.

### 12. The other gendered form of a surname was rejected (fixed in the EU pack)

In Czech, Slovak, Lithuanian and Latvian, and in Greek and Bulgarian, a woman's surname has its own
ending: `Nováková` for Novák, `Kazlauskienė` (married) or `Kazlauskaitė` (unmarried) for
Kazlauskas. A payer who uses the base form (`Jana Novák` for Jana Nováková) got `NO_MATCH` (score
0.43), because the forms differ by more than two letters. Forms one letter apart (`Kowalski` and
`Kowalska`, `Ivanov` and `Ivanova`) were already close matches by spelling.

A new rule-pack file, `surname-endings.csv`, lists the endings of each surname's forms (`-,ová`,
`ý,á`, `as,ienė,aitė,ė`, `os,ou` and others). When a personal name differs from the registered one
only in its last word, and the two words differ only in two endings of one line after at least
three shared letters, the result is a `CLOSE_MATCH` with `SURNAME_GENDER_FORM`. The UK pack has no
such file, so UK answers are unchanged.

The rule is kept narrow on purpose:
- **Every other word must be the same.** `Jan Novák` against `Jana Nováková` is still `NO_MATCH`:
  that is probably a husband and wife (golden case E073).
- **Only the last word.** Some endings also tell given names apart (`Andreas` and `Andrea`,
  `Martin` and `Martina`), so they are not read anywhere else. Such given names one letter apart are
  close matches by spelling, as before: the payer is shown the name held.
- **Personal names only.**

Hungarian names written surname first (`Kovács János` for János Kovács) were already close matches
with `WORD_ORDER_DIFFERENT`, which is what the EPC recommendations ask for. Golden cases E072 to
E078 cover these.

## Changes to the test data during this run

The first GLEIF run also found mistakes in how the project made its own variations, which inflated
false rejection. They were corrected before the figures above:
- umlauts were written out in Estonian and Hungarian legal forms (`OÜ` as `OUe`). Umlauts are now
  written out only in countries where that is a convention, and never in the legal form;
- part of a compound form was dropped (`KG` from `GmbH & Co. KG`), and a legal form after a comma was
  not found;
- the test's own comparison did not fold Ł or recognise `Single Member S.A.`, so one related pair
  was labelled as different entities;
- the synthetic data labelled `Begoña Gómez` against `Begoña Rodríguez Gómez` as a different
  surname, although Gómez is her second surname.

On the first run, false rejection on GLEIF was 2.21%, trivial miss 1.42% and spoof leak 0.02%.
Those figures mixed real gaps (findings 1 to 5) with these test-data mistakes and the
transliteration pairs, which are now reported apart.

## Known gaps in the golden set

None. `José García` against `José García López` (E033) and `Mª José Pérez` against `María José
Pérez` (E036) were known gaps and are now close matches (findings 7 and 11).

## What is not covered

- **Real personal names.** There is no public list of real EU personal name pairs with true
  labels. The personal figures come from project-written names.
- **Real outcomes.** Confirmed payments and reported fraud are the best evidence, and only a PSP
  has them. See recipe C in the [testkit README](../payee-match-testkit/README.md).
- **Same-entity labels.** On entity names these still come from variations the project chose, apart
  from the transliteration pairs.
- **The EPC recommendations v2.0.** The labels were checked against the text of EPC288-23 v2.0
  (November 2026; its footer still reads DRAFT). The umlaut labels are a project choice: v2.0 has no
  list of letter equivalences and leaves the conversion to the responder.
- **Later changes to matching.** Matching by the EPC217-08 conversion table and by sound
  (`PHONETIC_MATCH`) was added after the figures in this report were measured. Both are off in
  `MatchConfig.defaults()` and on in the EPC preset; measure your own data again with the preset you
  use (see the [testkit README](../payee-match-testkit/README.md)).

## Reproduce

```bash
mvn -DskipTests install
# Synthetic EU and golden gates (every build):
mvn -pl payee-match-testkit verify

# GLEIF: download the LEI-CDF golden copy CSV (about 490 MB); the latest file is listed at
# https://goldencopy.gleif.org/api/v2/golden-copies/publishes/latest (lei2, full_file, csv)
CP="payee-match-core/target/classes;payee-match-testkit/target/classes"
java -cp "$CP" com.khalabs.payeematch.testkit.GleifNamesSampler \
  20261217-1600-gleif-goldencopy-lei2-golden-copy.csv.zip gleif-names.tsv 2000
mvn -pl payee-match-testkit verify -Daccuracy.gleif=$PWD/gleif-names.tsv
```

(Use `:` instead of `;` in the classpath on Linux and macOS.) The reports are written to
`payee-match-testkit/target/accuracy/` without any names. A later golden copy gives a slightly
different sample, because entities join and leave the register.

Source of entity names: GLEIF LEI data, published under CC0 1.0. The sample is not included in the
repository.
