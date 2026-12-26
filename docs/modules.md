# Modules

| Module | Contents | State |
|---|---|---|
| `payee-match-core` | Matching engine, with the UK and EU rule packs (data files you can copy and extend) | Available |
| `payee-match-testkit` | Synthetic data, accuracy metrics and gates | Available |
| `payee-match-bom` | Version alignment | Available |
| `payee-match-bench` | Benchmarks (not published) | Development only |
| `payee-match-responder` | Answers UK Confirmation of Payee and EU Verification of Payee requests; no framework needed. Contains the protocol and security classes (UK account checks, modulus checking, EU messages, EDS loader, mutual TLS, OAuth tokens, message signatures) | Available |
| `payee-match-responder-spring-boot-starter` | Spring Boot starter that hosts the responder (optional) | Available |
| `payee-match-requester` | Client that sends UK Confirmation of Payee and EU Verification of Payee checks to other institutions. Contains the same protocol and security classes | Available |
| `payee-match-sandbox` | Local UK and EU responder with test accounts and faults, JUnit extension, Docker image | Available |
| `examples/demo-bank` | [Reference Spring Boot app](../examples/demo-bank/README.md) for a made-up bank that answers and sends checks (not published) | Example |


Use `payee-match-bom` to keep versions aligned. A matcher alone needs only `payee-match-core` and a rule pack.

The source modules `payee-match-protocol` and `payee-match-security` are not published on their own. Their classes are built into the `payee-match-responder` and `payee-match-requester` jars under the same package names, so an application that uses both has identical copies of them on its classpath.
