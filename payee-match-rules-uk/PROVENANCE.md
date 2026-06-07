# Provenance of the UK rule pack

Where the data in this module comes from. The files are in
`src/main/resources/payeematch/rules/uk/`.

## Sources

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

## Adding or changing entries

- An entry written from general knowledge needs nothing more: the file's row above covers it.
- An entry taken from anywhere else (for example a public register or a published list) needs its
  own row below, with the source, its licence and the date. Only use sources whose licence allows
  redistribution under Apache-2.0.
- Do not contribute material from non-public scheme specifications, commercial products or
  customer data.

## Entries from other sources

None.
