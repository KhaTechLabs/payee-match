# Provenance of the protocol module

Where the scheme knowledge in this module comes from. Nothing here is taken from the Pay.UK
Confirmation of Payee API specification, which is issued to participants and not public.

| What | Source | Notes |
|---|---|---|
| UK CoP reason codes (`UkCopReasonCode`): the code names, the outcome each goes with and whether the name is returned | Public participant documentation, read December 2026: Weavr's "Confirmation of Payee reason codes" pages (docs.weavr.io) and its "Confirmation of Payee Guide for Embedders" v1 (resources.weavr.io), which describes BANM as "Business account, name matches (Send personal)" and BAMM as "Business account, name may be a match (Send personal)"; Pay.UK's public CoP FAQ for close matches returning the account name | Descriptions are written by this project. Not checked against Pay.UK's scheme specification, which is not public. |
| Modulus checking algorithm (`ModulusChecker`) and the account number conversions (`UkAccountNumbers`) | Vocalink, "Validating account numbers: UK modulus checking", version 9.00, 13 July 2026, published on vocalink.com. The test cases were also run against version 9.20 and its tables on 2026-12-23 (see the [UK conformance table](../docs/uk-requirements-conformance.md)) | The code is written for this project from the public specification. Vocalink's weight and substitution tables are not included; users download them. |
| Vocalink test cases (`ModulusSpecTest`) | Same specification, chapter 3 | Sort codes and account numbers used as test inputs only. The test runs only when the user supplies Vocalink's tables. |
| Weight table rows in `ModulusCheckerTest` | Written for these tests | Made-up sort codes, except three rows that repeat the specification's worked examples. |
| Response mapping (`UkCopResponder`), including closed accounts answered as `AC01` | This project's design | Adopters should check it against the scheme rules. |
