# Demo Bank

A reference Spring Boot application for a made-up bank that uses payee-match on both sides of UK
Confirmation of Payee. It is an example to read and copy from, not a product: the accounts, sort
codes and keys are made up, and it is not published to Maven Central.

| Side | What happens | Code |
|---|---|---|
| Answering | Another institution checks a name against Demo Bank's accounts. The responder starter checks the signature and that the signing key belongs to the requester, looks the account up and answers with the right reason code. | `ledger/LedgerDirectory`, `format/DemoCopCodec`, `scheme/SchemeKeys`, `scheme/SchemeConfiguration`, `application.yml` |
| Sending | A customer adds a new payee. The payment screen calls `POST /api/payee-checks`, which checks the name with the payee's institution and returns advice for the customer. | `payments/RequesterConfiguration`, `payments/PayeeCheckController`, `payments/PayeeAdvice` |

The payee-match sandbox plays every other institution.

## Run it

You need JDK 17 or later and Maven. From the repository root:

```
mvn -pl examples/demo-bank -am package -DskipTests
```

Start the sandbox. It writes its certificates and keys to `sandbox-out/`:

```
java -cp "payee-match-sandbox/target/payee-match-sandbox-0.1.0-SNAPSHOT.jar:payee-match-sandbox/target/lib/*" \
  com.khalabs.payeematch.sandbox.Main --out sandbox-out
```

(On Windows use `;` between the classpath entries. Or run the sandbox's Docker image with
`-v "$PWD/sandbox-out:/sandbox/out"`; see [docs/sandbox.md](../../docs/sandbox.md).)

In another terminal, from the repository root, start Demo Bank:

```
java -jar examples/demo-bank/target/payee-match-demo-bank-0.1.0-SNAPSHOT.jar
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
6. **Login and limits.** `/api/payee-checks` has no authentication here. Put it behind online
   banking login, and rate-limit it per customer.

## Tests

`DemoBankTest` starts a sandbox, writes its files to a temporary folder, and starts Demo Bank
against them, just as above. It checks both sides end to end, including signed answers, timeouts
and invalid input.
