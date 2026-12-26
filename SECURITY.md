# Security policy

payee-match, developed and maintained by Kha Tech Labs, handles personal names, account identifiers, signing keys
and TLS credentials for payment checks. Please report anything that could weaken that, privately.

## Reporting a vulnerability

Use GitHub's private vulnerability reporting:
**Security → Report a vulnerability** on <https://github.com/KhaTechLabs/payee-match>.

Please do not open a public issue, pull request or discussion for a suspected vulnerability.

Include, where you can:

- the affected module and version, or commit;
- what an attacker can do, and what they need first (for example a valid client certificate);
- steps or a test that shows it;
- any fix you suggest.

Do not include real customer names or account details. Use made-up data, such as the sandbox
accounts.

## What happens next

- We acknowledge the report within 5 working days.
- We confirm or rule out the issue, and tell you which, within 15 working days.
- Fixes are released as a patch version. A GitHub security advisory is published, crediting you
  if you want, once the fix is out or after 90 days, whichever comes first. We agree any other
  date with you.

## Supported versions

Before 1.0, only the latest minor release gets security fixes. Upgrade to it to get a fix.

| Version | Supported |
|---|---|
| Latest 0.x release | Yes |
| Older 0.x releases | No |

## In scope

- Signature checking, replay protection and algorithm handling in the security classes (`com.khatechlabs.payeematch.security`).
- Mutual TLS, OAuth token and request checks in the responder, starter and requester.
- Personal data leaking into logs, metrics, exceptions, `toString` output or caches.
- Matching results that return an account name when they should not, or give `MATCH` for a
  clearly different name.
- Denial of service through small inputs, such as very long names or bodies.

## Out of scope

- The sandbox (`payee-match-sandbox`), which is for testing only and generates throwaway keys.
  Report it if it can be mistaken for, or used as, a production responder.
- Weaknesses in a bank's own deployment: its TLS proxy, key storage, network or scheme
  onboarding.
- Matching outcomes that differ from another provider's, unless they leak data or reach `MATCH`
  for a different person or business. Report these as ordinary issues.

## Using payee-match safely

See [docs/security.md](docs/security.md) for how transport and message security work, and the
settings a production responder or requester needs.
