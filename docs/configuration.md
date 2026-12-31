# Configuration guide

Everything that changes how names are judged is set in one immutable `MatchConfig`. Build it once,
hand it to the matcher and share the matcher between threads. Each `with...` method returns a
modified copy.

```java
MatchConfig config =
    MatchConfig.defaults()
        .withThresholds(0.92, 0.78)
        .withLegalFormMismatch(MatchOutcome.NO_MATCH)
        .withUnmatchedBusinessWords(MatchOutcome.CLOSE_MATCH)
        .withDisclosurePolicy(new DisclosurePolicy(false, false))
        .withSingleJointHolderCanMatch(false);

PayeeMatcher matcher =
    PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).config(config).build();

MatchResult result =
    matcher.evaluate(MatchRequest.of("Acme Ltd", "Acme PLC", AccountType.BUSINESS, "GB"));
```

## Settings

| Setting | Method | Default | What it does |
|---|---|---|---|
| Match threshold | `withThresholds(match, close)` | 0.92 | Score at or above this gives `MATCH`. |
| Close-match threshold | `withThresholds(match, close)` | 0.78 | Score at or above this (and below the match threshold) gives `CLOSE_MATCH`; below it, `NO_MATCH`. Must satisfy `0 < close < match <= 1`. |
| Legal form mismatch | `withLegalFormMismatch(outcome)` | `CLOSE_MATCH` | Best outcome when both business names carry a legal form and the forms differ (`Ltd` vs `PLC`). `NO_MATCH` rejects them; `MATCH` ignores the difference. A legal form on only one side is not a mismatch. |
| Unmatched business words | `withUnmatchedBusinessWords(outcome)` | `MATCH` | Best outcome when a business name has a word the other lacks (`Quantum Construction Verification` vs `Quantum Construction`). `MATCH` means the score alone decides. `CLOSE_MATCH` or `NO_MATCH` caps any such pair. Has no effect on personal names. |
| Disclosure | `withDisclosurePolicy(policy)` | disclose on close match, personal and business | Whether the registered name is returned on a `CLOSE_MATCH`. See below. |
| Single joint holder | `withSingleJointHolderCanMatch(bool)` | `true` | When `false`, matching only one holder of a joint account gives at most `CLOSE_MATCH`. |
| Trading name | `withTradingNameCanMatch(bool)` | `false` | When `true`, matching a trading name can give `MATCH`; otherwise at most `CLOSE_MATCH`. |
| Second surname left out | `withSecondSurnameOmittedIsCloseMatch(bool)` | `false` | When `true`, a personal name given as the registered name without its last word, with at least two words left and each the same (`José García` for `José García López`, as is common in Spain), is a `CLOSE_MATCH` with `SECOND_SURNAME_OMITTED`. Otherwise the score decides, which usually gives `NO_MATCH`. |
| Surname alone | `withSurnameAloneIsCloseMatch(bool)` | `false` | When `true`, a personal name given as the surname alone (`Dupont` for `Jean Dupont`, or one part of a double-barrelled surname) is a `CLOSE_MATCH` with `SURNAME_ONLY`, and the registered name can be disclosed. When the account type is `UNKNOWN`, only with a typed title (`Mme Dupont`), because the name may be a business (`Hotel` for `Spa Hotel`). Otherwise the score decides, which usually gives `NO_MATCH`. |
| Request limits | `withLimits(new MatchLimits(chars, words, listSize))` | 256 / 32 / 8 | Requests above a limit throw `RequestLimitExceededException` before any matching. |

## EU Verification of Payee

`MatchConfig.epcRecommendations()` is the default configuration adjusted to the EPC
*Recommendations for the Matching Processes under the VOP Scheme Rulebook* (EPC288-23): a trade name
can match, the full name of one joint holder matches, a surname given alone or a name without its
second surname is a close match, and two
business names that differ by a word (`unmatchedBusinessWords`) are at most a close match.
Use it with the `eu` rule pack:

```java
PayeeMatcher matcher =
    PayeeMatcher.builder()
        .rulePack(RulePack.classpath("eu"))
        .config(MatchConfig.epcRecommendations())
        .build();
```

The recommendations leave the decision to the responding bank, so every setting can still be
changed. They assume that trade names are reliable, for example taken from the bank's own records
or the LEI register; if yours are not, keep `withTradingNameCanMatch(false)`.

Caps and thresholds work together: a cap lowers the outcome and the returned score is clamped just
below the threshold of the outcome it ended at, so score and outcome never disagree.

## Disclosure of the registered name

```java
DisclosurePolicy.defaults();                 // disclose on close match, both account types
DisclosurePolicy.never();                    // never disclose
new DisclosurePolicy(true, false);           // personal yes, business no
```

The name is only ever returned on `CLOSE_MATCH`, never on `MATCH` or `NO_MATCH`. Whether disclosure
is allowed is a legal and scheme decision for the adopting institution; get data-protection advice
before enabling it. If you disclose nothing, `MatchResult.matchedName()` is empty.

## Account types

`MatchRequest.of(submitted, registered, accountType, country)` takes `PERSONAL`, `BUSINESS` or
`UNKNOWN`. `UNKNOWN` (also used when the type is `null`) treats the account as a business if either
name has a legal form and otherwise keeps the better of the personal and business results.

Pass the real type when you have it. With `UNKNOWN`, the allowances for people apply only when the typed
name has a title (`Mr`, `Mme`), because the name may be a business:

- a surname given alone is not a close match by that rule (`Hotel` for `Spa Hotel`);
- a middle word that only one name has gives at most `CLOSE_MATCH` (`Grand Hotel` for `Grand Spa Hotel`, but
  also `John Smith` for `John Paul Smith`).

## Rule packs

`RulePack.classpath("uk")` loads UK honorifics, legal forms, nicknames and abbreviations, and
`RulePack.classpath("eu")` the same for EU, EEA and other SEPA
countries. The `eu` pack extends `uk`, whose English-language data serves Ireland, Malta and
Cyprus; it serves every country it lists except GB, which stays with `uk`. A country
without a registered pack uses the generic pack (normalisation and scoring only). Register several
packs with repeated `.rulePack(...)` calls; the request's country picks one.

## Adding and removing rules

To change a few rules, create your own pack that extends `uk` and lists only the differences. Put
the files on your application's classpath, for example under `src/main/resources`:

```
payeematch/rules/acme-uk/
├── pack.properties          required
├── nicknames.csv            entries to add
└── nicknames.remove.csv     entries of the parent to drop
```

`pack.properties`:

```properties
extends=uk
version=1
# countries=GB   (optional: inherited from the parent)
```

```java
PayeeMatcher matcher =
    PayeeMatcher.builder().rulePack(RulePack.classpath("acme-uk")).build();
```

Every rule file of a pack can be added to, and has a matching removal file: `nicknames`,
`abbreviations` and `legal-forms` (`.csv`), and `honorifics`, `noise-words` and `trading-markers`
(`.txt`), and `joint-words` (`.txt`): words that join the holders of a joint account besides "and"
and `&`, such as `et` or `und`. Avoid one-letter words, which also join the two surnames of one
person (`Ortega y Gasset`). And `surname-endings` (`.csv`): the endings of one surname's male and
female forms, such as `-,ová` (`-` is no ending) for `Novák` and `Nováková`. When a personal
name differs from the registered one only in its last word, and the two words share at least three
letters and differ only in two endings of one line, the result is a `CLOSE_MATCH` with `SURNAME_GENDER_FORM`. A
removal line repeats a whole line. The UK pack has none; the EU pack covers Czech, Slovak, Polish,
Lithuanian, Latvian, Greek and Bulgarian surnames.

- **CSV lines** are `canonical,variant,...`. An added line with an existing first word extends that
  group. A removal line such as `robert,bert` drops one variant; `william` alone drops the group.
- **Order:** the parent's entries, then your removals, then your additions. To remap an
  abbreviation or legal form, remove it and add it again.
- **Errors at load time:** removing an entry that does not exist, or giving one abbreviation or
  legal form two meanings, throws `IllegalArgumentException`. A removal can therefore fail after a
  library upgrade that changes the parent.
- **Misspelled file names are ignored**, so test that each change has the effect you expect.
- **Single words only** for nicknames and abbreviations.
- **Versions:** results record both, for example `acme-uk@1+uk@0.1.0`. Raise your `version` with
  every change.

Each added nickname or abbreviation lets more name pairs through, so check the effect on your own
labelled data.

## Calibrating

Run the testkit on your own labelled data to see the effect of any setting before using it; see the
[testkit README](../payee-match-testkit/README.md), including its `--sweep` option.

### Combining packs

A pack may extend more than one pack. List them in the order they should be read; a later pack adds
to the earlier ones, and its removal files apply to what was read before it:

```properties
extends=uk,eu
version=1
```

Or combine packs in code, without writing a pack file:

```java
RulePack pack = RulePack.classpath("uk", "eu", "acme");
```

A pack named twice, such as `uk` here (the `eu` pack extends it), is read once. The countries of the
result are those of all the packs, unless your pack declares its own `countries`. The `eu` pack
lists its own countries, which replace those of `uk`: `extends=eu` brings the UK data but does not
serve `GB`. Use `extends=uk,eu` to serve both.

### Legal forms before the name

`leading-legal-forms.txt` lists, one per line, the legal forms that may also stand before a business name
(`SARL Boulangerie Martin`, `UAB Baltic Foods`). A form must also be in `legal-forms.csv`; otherwise the line
has no effect. The EU pack lists French, Italian, Romanian and Baltic forms; the UK pack has none. Forms that often start an
ordinary name are left out on purpose (`EV Charging`, `PC Repairs`, `AS Roma`). A form of up to three
letters gives a full match only when both names carry it; on one side only it is at most a `CLOSE_MATCH`.
Remove entries with `leading-legal-forms.remove.txt`.

### Copying the files

The `uk` and `eu` packs are ordinary files in `payee-match-core`, in
`src/main/resources/payeematch/rules/uk` and `.../eu`. To change many rules, copy a folder from
GitHub (use the tag of the release you depend on) into your application under a new id, for example
`payeematch/rules/acme-uk/`, edit it, and load that id. Remove the `extends` line if the copy is
meant to stand alone.
