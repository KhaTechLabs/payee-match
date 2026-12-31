# Outcomes and reason codes

Every `MatchResult` carries an outcome, a score and a **non-empty set of reason codes**. The codes
explain the decision for audit, complaint handling and model-risk review. They are part of the
public contract.

**Stability policy.** Codes may be added in a minor release. A code is never renamed or removed
without a major release. Do not depend on the *order* of codes in a result or on the numeric
position of an enum constant; treat the result as a set.

## How an outcome is decided

1. Each word of the submitted name is compared with each word of the registered name (exact,
   abbreviation, initial, nickname, typo, similar spelling). Words are aligned one-to-one so that the
   total weighted similarity is highest.
2. The aligned words give a **score** between 0 and 1. A surname-like last word weighs most, a first
   name next, middle names least. All parts of a hyphenated surname weigh the same. In business names
   every word weighs the same.
3. The score is mapped to an outcome with the two configured thresholds (`MatchConfig`; defaults
   0.92 for `MATCH` and 0.78 for `CLOSE_MATCH`).
4. Some findings **cap** the outcome whatever the score is. The final outcome is the weaker of the
   score-based outcome and the cap. When a cap lowers the outcome, the reported score is clamped just
   below the threshold, so score and outcome never disagree.

The caps are deliberate: a clean `MATCH` is reserved for names that are the same after trivial
normalisation. Anything that needed interpretation (an initial, a nickname, a typo) is at most a
`CLOSE_MATCH`, which is the signal to warn the payer.

## Codes

"Cap" is the best outcome the code allows. "none" means the code is informational and only the score
decides.

| Code | Cap | Emitted when | Example |
|---|---|---|---|
| `EXACT_NORMALIZED` | none | The names are identical after case, spacing and punctuation normalisation **and nothing else applies**. Present only when no other code is. | `  JOHN   SMITH ` vs `John Smith` |
| `TITLE_STRIPPED` | none | A leading honorific (Mr, Dr, Prof...) was ignored on either side. Personal accounts only. | `Dr. Jane Doe` vs `Jane Doe` |
| `DIACRITIC_FOLDED` | none | Matched words differ only in accents or letter variants such as the Polish l-stroke, or one side writes an umlaut as two letters (ä, ö, ü as ae, oe, ue; ø as oe; å as aa; æ as a), which this engine accepts (EPC288-23 v2.0 leaves such conversions to the responder). | `Łukasz` vs `Lukasz`, `Müller` vs `Mueller` |
| `SUFFIX_NORMALIZED` | none | A legal form (Ltd, PLC...) is on one name only, or both carry the same form spelled differently or in another place (`SARL Dupont` vs `Dupont SARL`). A form of up to three letters written before the name on one side only (`SA Dupont` vs `Dupont`) caps the outcome at `CLOSE_MATCH`, because it may be part of the name. Business names. | `Acme Ltd` vs `ACME LIMITED` |
| `LEGAL_FORM_MISMATCH` | `CLOSE_MATCH` by default; set with `MatchConfig.withLegalFormMismatch` | Both names carry a legal form and the forms differ. | `Acme Ltd` vs `Acme PLC` |
| `ABBREVIATION_EXPANDED` | none (`CLOSE_MATCH` when `abbreviationIsCloseMatch` is on, as in the EPC preset) | A business abbreviation from the rule pack was treated as equal to its full word. | `Acme Tech` vs `Acme Technologies` |
| `INITIAL_EXPANSION` | `CLOSE_MATCH` | An initial was matched against a full name. | `J. A. Smith` vs `John Andrew Smith` |
| `NICKNAME_MATCH` | `CLOSE_MATCH` | A short form was matched against the formal name via the rule pack. | `Bob Taylor` vs `Robert Taylor` |
| `EDIT_DIST_1` | `CLOSE_MATCH` | A word differs by one edit (insertion, deletion, substitution or adjacent swap). Words of 4+ characters. A missing or extra hyphen in a hyphenated word (`SmithJones` for `Smith-Jones`) also counts as one edit. | `Jhon Smith` vs `John Smith` |
| `EDIT_DIST_2` | `CLOSE_MATCH` | A word differs by two edits. Words of 8+ characters. | `Fitzgerald` vs `Fitzgarld` |
| `PHONETIC_MATCH` | `CLOSE_MATCH` | Words differ only by letters that sound the same (`ph`/`f`, `c`/`k`, `y`/`i`, `ei`/`ay`, `th`/`t`, `z`/`s`, a silent `h`, doubled letters). Words of 4+ letters; business names only with the same legal form. Only when `phoneticMatch` is on (EPC preset). | |
| `SIMILAR_SPELLING` | `CLOSE_MATCH` | A word is highly similar by Jaro-Winkler (0.94 or more) without being within edit tolerance. Words of 6+ characters. | |
| `WORD_ORDER_DIFFERENT` | `CLOSE_MATCH` | The same words appear in a different order. | `Smith John` vs `John Smith` |
| `MIDDLE_NAME_OMITTED` | none; at most `CLOSE_MATCH` when the account type is `UNKNOWN` and the typed name has no title | The registered name has a middle word the payer left out, and every other word lines up: all typed words matched, as did the registered first name and surname. Otherwise an unmatched middle word is `TOKENS_UNMATCHED`. The score drops slightly. | `John Smith` vs `John Andrew Smith` |
| `COMPOUND_SURNAME_PARTIAL` | `CLOSE_MATCH` | Part of a hyphenated surname is present on one side only. | `Anna Jones` vs `Anna Smith-Jones` |
| `TOKENS_UNMATCHED` | none by default; for business names set with `MatchConfig.withUnmatchedBusinessWords`; for a name read as personal, at most `CLOSE_MATCH` when the account type is `UNKNOWN` and the typed name has no title | One or more words have no counterpart (other than the cases above). The score drops; a name with too many such words ends as `NO_MATCH` through the score. | `PayPal` vs `PayPal Security Team` |
| `JOINT_HOLDER_MATCH` | `CLOSE_MATCH` if `singleJointHolderCanMatch` is false | The name matched one holder of a joint account, or each holder in turn. Only when the outcome is not `NO_MATCH`. | `Sarah Jenkins` vs `David Jenkins & Sarah Jenkins` |
| `TRADING_NAME_MATCH` | `CLOSE_MATCH` unless `tradingNameCanMatch` is true | The name matched a trading name (`t/a`) instead of the legal name. Only when the outcome is not `NO_MATCH`. | `Joe's Cafe` vs `Joseph Smith t/a Joe's Cafe` |
| `HOMOGLYPH_PENALTY` | `NO_MATCH` | A lookalike character was detected: capital `I` for `l`, `1` for `l`, `0` for `o`, or Cyrillic or Greek letters imitating Latin ones. Also raised when a legal form or honorific is only recognised after mapping lookalikes. | `BarcIays Bank` vs `Barclays Bank PLC` |
| `BELOW_THRESHOLD` | n/a | The outcome is `NO_MATCH` because the score is below the close-match threshold. Not emitted together with `HOMOGLYPH_PENALTY`. | `David Smith` vs `Michael Smith` |
| `TRANSLITERATED` | none | A word written wholly in Greek or Cyrillic matched its Latin spelling. Greek is read with ELOT 743 (the Greek passport system), Cyrillic with the Bulgarian official system; another romanisation (`Sergej` for `Сергей`, read as `Sergey`) is one or two edits and so a `CLOSE_MATCH`. A word that mixes scripts is never transliterated: it is a lookalike (`HOMOGLYPH_PENALTY`). | `Ivan Petrov` vs `Иван Петров` |
| `SECOND_SURNAME_OMITTED` | none; raises the outcome to `CLOSE_MATCH` | Only when `MatchConfig.secondSurnameOmittedIsCloseMatch` is set: a personal name that is the registered name without its last word, at least two words left and each the same. The score is raised to the close-match threshold. | `José García` vs `José García López` |
| `SURNAME_ONLY` | none; raises the outcome to `CLOSE_MATCH` | Only when `MatchConfig.surnameAloneIsCloseMatch` is set: a personal name given as one word that is the registered surname (or one part of a double-barrelled surname) and nothing else. When the account type is `UNKNOWN`, the typed name must also carry a title (`Mme Dupont`). The score is raised to the close-match threshold. | `Dupont` vs `Jean Dupont` |
| `SURNAME_GENDER_FORM` | none; raises the outcome to `CLOSE_MATCH` | A personal name that differs from the registered one only in its last word, given in the other gendered form of the same surname as the rule pack's `surname-endings.csv` defines it. Every other word is the same and in the same place. Also added when the spelling alone already made the result a close match. | `Jana Novák` vs `Jana Nováková` |
| `WORD_SPACING_DIFFERENT` | `CLOSE_MATCH` | Two or three neighbouring words of one name are written as one word in the other, with exactly the same spelling once joined. Personal and business names, either way round. A different spelling (`Abdul Rahman` vs `Abdulrahim`) is not joined, and a lookalike is still `NO_MATCH`. | `Abdul Rahman Khan` vs `Abdulrahman Khan` |

## Reading a result

- **Several codes at once is normal.** `Dr. J. Smith` against `John Smith` gives
  `TITLE_STRIPPED` and `INITIAL_EXPANSION`; the initial caps it at `CLOSE_MATCH`.
- **A `MATCH` can carry codes.** Codes with no cap record what was ignored, not a doubt.
- **No code means no explanation was lost.** `EXACT_NORMALIZED` is added only when nothing else is.
- **The rule-set version** (for example `uk@0.1.0`) is recorded with every result so a decision can be
  reproduced later with the same rule pack.

## What the codes do not say

A `MATCH` shows that the names agree, not that the payment is safe. Treat the outcome as one input
to your fraud decisioning, not as its result.
