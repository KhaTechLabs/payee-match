# Provenance of the rule data

Where the data in the UK and EU rule packs comes from. The files are in
`src/main/resources/payeematch/rules/uk/` and `.../eu/` of this module.

## UK pack

### Sources

All current entries were written for this project from general knowledge and public naming
conventions. They were not copied from a dataset, a commercial product or restricted payment scheme
material, and they have not been individually checked against an authoritative reference.

| File | Contents | Source | Licence | Added |
|---|---|---|---|---|
| `abbreviations.csv` | Business word abbreviations | Project-authored, general knowledge | Apache-2.0 | 2026-12-09 |
| `honorifics.txt` | Titles ignored on personal names | Project-authored, general knowledge | Apache-2.0 | 2026-12-09 |
| `legal-forms.csv` | Company legal forms | Project-authored, public naming conventions | Apache-2.0 | 2026-12-09 |
| `nicknames.csv` | Short forms of given names | Project-authored, general knowledge | Apache-2.0 | 2026-12-09 |
| `noise-words.txt` | Leading words ignored on business names | Project-authored, general knowledge | Apache-2.0 | 2026-12-09 |
| `trading-markers.txt` | "Trading as" markers | Project-authored, public naming conventions | Apache-2.0 | 2026-12-09 |

`pack.properties` holds the pack version and country code, not rule data.

### Adding or changing entries

- An entry written from general knowledge needs nothing more: the file's row above covers it.
- An entry taken from anywhere else (for example a public register or a published list) needs its
  own row below, with the source, its licence and the date. Only use sources whose licence allows
  redistribution under Apache-2.0.
- Do not contribute material from non-public scheme specifications, commercial products or
  customer data.

### Entries from other sources

None.

## EU pack

The EU pack extends the UK pack (`extends=uk`), so the UK entries also apply; see the UK pack above.

### Sources

All current entries were written for this project from general knowledge and public naming
conventions: the names of company legal forms as used in each country's company law, common
titles, and well-known short forms of given names. They were not copied from a dataset, a
commercial product or restricted payment scheme material, and they have not been individually
checked against an authoritative reference such as the ISO 20275 Entity Legal Forms list.

The equivalences of letters with umlauts and their two-letter spellings (ä and ae, ø and oe, å and
aa) are a project choice, built into the engine and not stored in this pack. Version 1 of the EPC
recommendations listed them; version 2.0 of *EPC Recommendations for the Matching Processes under
the VOP Scheme Rulebook* (EPC288-23) does not. It tells the responder to convert its stored name to
the limited Latin character set (EPC217-08) before comparing, so the responder decides how
`Mueller` and `Müller` compare.

| File | Contents | Source | Licence | Added |
|---|---|---|---|---|
| `abbreviations.csv` | Business word abbreviations | Project-authored, general knowledge | Apache-2.0 | 2026-12-16 |
| `honorifics.txt` | Titles ignored on personal names | Project-authored, general knowledge | Apache-2.0 | 2026-12-16 |
| `joint-words.txt` | Words joining the holders of a joint account | Project-authored, general knowledge | Apache-2.0 | 2026-12-16 |
| `leading-legal-forms.txt` | Legal forms that may stand before the name | Project-authored, public naming conventions | Apache-2.0 | 2026-12-31 |
| `legal-forms.csv` | Company legal forms of EU, EEA and other SEPA countries | Project-authored, public naming conventions | Apache-2.0 | 2026-12-16 |
| `nicknames.csv` | Short forms of given names | Project-authored, general knowledge | Apache-2.0 | 2026-12-16 |
| `noise-words.txt` | Leading words ignored on business names | Project-authored, general knowledge | Apache-2.0 | 2026-12-16 |
| `surname-endings.csv` | Endings of the male and female forms of one surname (Czech, Slovak, Polish, Lithuanian, Latvian, Greek, Bulgarian) | Project-authored, public naming conventions | Apache-2.0 | 2026-12-18 |
| `trading-markers.txt` | "Trading as" markers | Project-authored, public naming conventions | Apache-2.0 | 2026-12-16 |

`pack.properties` holds the pack version, its parent and country codes, not rule data.

### Adding or changing entries

- An entry written from general knowledge needs nothing more: the file's row above covers it.
- An entry taken from anywhere else (for example a public register or a published list) needs its
  own row below, with the source, its licence and the date. Only use sources whose licence allows
  redistribution under Apache-2.0.
- Do not contribute material from non-public scheme specifications, commercial products or
  customer data.
- A legal-form abbreviation is written without dots or spaces between single letters (`sro` for
  s.r.o.), and Greek or Cyrillic forms in Latin transliteration (`ood` for ООД). The pack test
  checks that every form is recognised as written in practice.
