# Demo Bank

A reference Spring Boot application for a made-up bank that uses payee-match on both sides of UK
Confirmation of Payee and, for its euro branch, of EU Verification of Payee. It is an example to
read and copy from, not a product: the accounts, sort codes, IBANs, BICs and keys are made up, and
it is not published to Maven Central.

| Side | What happens | Code |
|---|---|---|
| Answering | Another institution checks a name against Demo Bank's accounts. The responder starter checks the signature and that the signing key belongs to the requester, looks the account up and answers with the right reason code. | `ledger/LedgerDirectory`, `format/DemoCopCodec`, `scheme/SchemeKeys`, `scheme/SchemeConfiguration`, `application.yml` |
| Sending | A customer adds a new payee. The payment screen calls `POST /api/payee-checks`, which checks the name with the payee's institution and returns advice for the customer. | `payments/RequesterConfiguration`, `payments/PayeeCheckController`, `payments/PayeeAdvice` |
| Answering (EU) | Another PSP verifies a payee at the euro branch. The responder starter checks the requester's certificate and BIC against the directory, looks the IBAN up and answers `MTCH`, `CMTC`, `NMTC` or `NOAP`. | `eu/EuLedgerDirectory`, `eu/EuSchemeConfiguration`, `application.yml` |
| Sending (EU) | Before a euro transfer, the payment screen calls `POST /api/eu/payee-checks`, which verifies the name or LEI with the payee's PSP. | `eu/EuSchemeConfiguration`, `eu/EuPayeeCheckController`, `eu/EuPayeeAdvice` |

The payee-match sandbox plays every other institution.

## Run it

You need JDK 17 or later and Maven. From the repository root:

```
mvn -pl examples/demo-bank -am package -DskipTests
```

Start the sandbox (`VERSION` is the version you built). It writes its certificates and keys to `sandbox-out/`:

```
java -cp "payee-match-sandbox/target/payee-match-sandbox-VERSION.jar:payee-match-sandbox/target/lib/*" \
  com.khatechlabs.payeematch.sandbox.Main --out sandbox-out
```

(On Windows use `;` between the classpath entries. Or run the sandbox's Docker image with
`-v "$PWD/sandbox-out:/sandbox/out"`; see [docs/sandbox.md](../../docs/sandbox.md).)

In another terminal, from the repository root, start Demo Bank:

```
java -jar examples/demo-bank/target/payee-match-demo-bank-VERSION.jar
```

It reads the files from `sandbox-out/` and listens on port 8080. Set `SANDBOX_OUT` for another
folder, and `SANDBOX_URL` if the sandbox is not at `https://localhost:8443`.

## Try it

### Check a payee at another bank

Sort codes 112233 and 112244 belong to the sandbox. See the
[sandbox scenarios](../../docs/sandbox.md) for every account it holds.

```
curl -X POST http://localhost:8080/api/payee-checks -H 'Content-Type: application/json' \
  -d '{"sortCode":"11-22-33","accountNumber":"10000001","name":"Jonathon Smith","accountType":"PERSONAL"}'
```

```json
{"action":"REVIEW","headline":"The name is a close match",
 "message":"The account holder's name is Jonathan Smith. If this is who you mean to pay, update the name and continue.",
 "outcome":"CLOSE_MATCH","reasonCode":"MBAM","accountName":"Jonathan Smith","failure":null,"checkId":"..."}
```

Behind that call, Demo Bank fetched an access token from the sandbox with a signed client
assertion, sent the check over mutual TLS with a detached signature, and checked the signature on
the answer.

| `action` | When | What the payment screen should do |
|---|---|---|
| `PROCEED` | The name matches | Continue |
| `REVIEW` | Close match, or the wrong account type | Show the returned name, or the type, and ask the customer to confirm |
| `WARN` | The name does not match, or the account does not exist | Warn clearly before letting the customer go on |
| `UNABLE` | Opted out, switched, timed out, or no institution for the sort code | Say the name could not be checked; never treat it as a pass |

Try `90000001` (the sandbox times out) or `10000005` (opted out) to see `UNABLE`.

### Check a name against Demo Bank

Here Demo Bank answers, as another institution's requester would see it. In this local setup the
responder runs in proxy mode without signatures, so curl can call it; production signs.

```
curl -X POST http://localhost:8080/payee-match/uk/cop -H 'Content-Type: application/json' \
  -H 'x-client-id: other-bank' \
  -d '{"sortCode":"445566","accountNumber":"20000003","name":"Riverside Bakes","accountType":"BUSINESS"}'
```

```json
{"outcome":"CLOSE_MATCH","reasonCode":"MBAM","accountName":"Riverside Bakes"}
```

Demo Bank's accounts, all on sort code 445566:

| Account | Holder | Notes |
|---|---|---|
| 20000001 | Amelia Hughes | Personal |
| 20000002 | Thomas Wright and Grace Wright | Joint |
| 20000003 | Riverside Bakery Limited | Business, trades as Riverside Bakes |
| 20000004 | Daniel Okafor | Business, trades as Okafor Electrical |
| 20000005 | Sophie Turner | Opted out of name checks (OPTO) |
| 20000006 | Harry Evans | Closed (AC01) |
| 20000007 | Chloe Baker | Switched to another bank (CASS) |

The audit log shows each check with its outcome and timing, but never the name or account number.
Health and metrics are at `/actuator/health` and `/actuator/metrics`.

### EU: verify a payee at another PSP

The sandbox holds the IBANs on the German bank code 00000001 (BIC `SBOXDEF0XXX`). See the
[sandbox's EU accounts](../../docs/sandbox.md#eu-verification-of-payee).

```
curl -X POST http://localhost:8080/api/eu/payee-checks -H 'Content-Type: application/json' \
  -d '{"iban":"DE44 0000 0001 0000 0000 01","name":"Jurgen Mueler"}'
```

```json
{"action":"REVIEW","headline":"The name is a close match",
 "message":"The account holder's name is Jürgen Müller. If this is who you mean to pay, update the name and continue.",
 "outcome":"CLOSE_MATCH","reasonCode":"CMTC","accountName":"Jürgen Müller","failure":null,"checkId":"..."}
```

For a business, send its LEI instead of the name:
`{"iban":"DE87000000010000000003","lei":"5299009N8OZ9BFHT6V31"}`. Try `DE17000000010000000099` (not
held: `NOAP`) or `DE33000000090000000001` (a PSP outside the scheme: `NOT_IN_DIRECTORY`) to see
`UNABLE`.

Behind that call, Demo Bank found the payee's PSP from the IBAN's bank code, its endpoint in its
copy of the EPC Directory Service, and sent the check over mutual TLS. The scheme has no tokens and
no message signatures. Locally Demo Bank borrows the sandbox requester's identity (BIC
`SBRQDEF0XXX`, certificate `client.crt` with PSD2 identifier `PSDXX-SBX-REQUESTER`), because the
sandbox accepts checks only from it.

### EU: verify a payee at Demo Bank

The responder runs in proxy mode, as behind a gateway that terminates mutual TLS and forwards the
requester's certificate in `x-client-cert`. The request must name a requester listed in Demo
Bank's directory with that certificate's PSD2 identifier: locally, the sandbox requester. With
`sandbox-out/client.crt` and a request id and timestamp:

```
CERT=$(grep -v -- ----- sandbox-out/client.crt | tr -d '\n')
curl -X POST http://localhost:8080/vop/v1/payee-verifications -H 'Content-Type: application/json' \
  -H "x-client-cert: $CERT" -H "X-Request-ID: $(uuidgen)" \
  -H "X-Request-Timestamp: $(date -u +%Y-%m-%dT%H:%M:%SZ)" \
  -d '{"party":{"name":"Jana Novak"},"partyAccount":{"iban":"DE95000000020000000004"},
       "partyAgent":{"financialInstitutionId":{"bicfi":"DEMODEF0XXX"}},
       "requestingAgent":{"financialInstitutionId":{"bicfi":"SBRQDEF0XXX"}}}'
```

```json
{"partyNameMatch":"CMTC","matchedName":"Jana Novakova"}
```

The close name comes back in the basic Latin characters every PSP must accept. A request without a
certificate, or from a BIC the directory lists with another identifier, is refused with 401 and
`CLIENT_INVALID` or `CLIENT_INCONSISTENT`.

The euro branch's accounts, on bank code 00000002 (BIC `DEMODEF0XXX`):

| IBAN | Holder | Notes |
|---|---|---|
| DE79000000020000000001 | Katharina Weber | Personal |
| DE52000000020000000002 | Lena Fischer and Jonas Fischer | Joint |
| DE25000000020000000003 | Lindner Werkzeuge GmbH | Business, trades as Lindner Tools, LEI `DEMO00LINDNER0000098` |
| DE95000000020000000004 | Jana Nováková | Personal |
| DE68000000020000000005 | Felix Braun | Closed: `NOAP` |

## Making it real

What a participant replaces, in order of importance:

1. **The codec.** `DemoCopCodec` uses the sandbox's made-up JSON. Write one for the message format
   in Pay.UK's specification, which participants receive and which is not public.
2. **The ledger.** `Ledger` holds seven accounts in memory. Look accounts up in your own systems,
   within the responder's time limit.
3. **Keys and participants.** `SchemeKeys` (keys and who owns each) and the participant list in `application-local.yml`
   stand in for the scheme directory. Read keys and endpoints from the directory and refresh them.
4. **Signing.** Turn responder signing on, with your key from your secret store. See
   `application-production.yml` for the shape of a production setup, and
   [docs/security.md](../../docs/security.md).
5. **The payer wording.** `PayeeAdvice` has example messages. Follow Pay.UK's guidance on what to
   tell payers, and your own conduct rules.
6. **Login and limits.** `/api/payee-checks` and `/api/eu/payee-checks` have no authentication
   here. Put them behind online banking login, and rate-limit them per customer.
7. **EU: the directory and bank codes.** `demo.eu.directory` and `demo.eu.bank-codes` stand in for
   the EPC Directory Service and a national bank-code register. Build the `EpcDirectory` from your
   copy of the EDS and rebuild it when the copy is refreshed; resolve BICs from the register.
8. **EU: the certificate.** Use your eIDAS QWAC for mutual TLS, trust the qualified trust service
   providers that issue PSD2 certificates, and leave `require-qwac` on (it is off locally only
   because the sandbox certificate is not a qualified one).

## Tests

`DemoBankTest` starts a sandbox, writes its files to a temporary folder, and starts Demo Bank
against them, just as above. It checks both sides of both schemes end to end, including signed
answers, certificate checks, timeouts and invalid input.
