# Modules

| Module | Contents | State |
|---|---|---|
| `payee-match-core` | Matching engine | Available |
| `payee-match-rules-uk` | UK honorifics, legal forms, nicknames and abbreviations | Available |
| `payee-match-rules-eu` | EU rules: SEPA character conversion, legal forms, abbreviations, optional phonetic match (EPC matching recommendations) | Available |
| `payee-match-testkit` | Synthetic data, accuracy metrics and gates | Available |
| `payee-match-protocol` | UK account checks, modulus checking, Confirmation of Payee answers, EU Verification of Payee messages and EDS directory loader | Available |
| `payee-match-bom` | Version alignment | Available |
| `payee-match-bench` | Benchmarks (not published) | Development only |
| `payee-match-security` | Mutual TLS, OAuth tokens with signed client assertions, detached message signatures | Available |
| `payee-match-responder` | Answers UK Confirmation of Payee and EU Verification of Payee requests; no framework needed | Available |
| `payee-match-responder-spring-boot-starter` | Spring Boot starter that hosts the responder (optional) | Available |
| `payee-match-requester` | Client that sends UK Confirmation of Payee and EU Verification of Payee checks to other institutions | Available |
| `payee-match-sandbox` | Local UK and EU responder with test accounts and faults, JUnit extension, Docker image | Available |
| `examples/demo-bank` | [Reference Spring Boot app](../examples/demo-bank/README.md) for a made-up bank that answers and sends checks (not published) | Example |


Use `payee-match-bom` to keep versions aligned. A matcher alone needs only `payee-match-core` and a rule pack.
