# Sandbox: a local responder for testing

`payee-match-sandbox` is a UK Confirmation of Payee and EU Verification of Payee responder that
runs on your machine or in your tests. Use it to test a requester (yours, or the [UK](uk-requester.md)
or [EU](eu-verification-of-payee.md#sending-a-request-requester) requester client) without a scheme
connection; the EU part is described in [EU Verification of Payee](#eu-verification-of-payee). It provides:

- about 300 made-up accounts, including one fixed account for each situation a requester must
  handle
- the same name matching and reason codes as the responder
- mutual TLS, access tokens and signed messages, with throwaway keys made at start-up
- faults on demand: slow answers, errors, bad signatures, dropped connections

It runs on the JDK's own HTTP server and does not need Spring.

**Test use only.** The keys are throwaway, the accounts are made up, and the message format is
the sandbox's own (see [Message format](#message-format)).

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-sandbox</artifactId>
  <version>VERSION</version>
  <scope>test</scope>
</dependency>
```

## In JUnit tests

```java
class PaymentFlowTest {

  @RegisterExtension
  static final PayeeMatchSandboxExtension SANDBOX = new PayeeMatchSandboxExtension();

  @Test
  void warnsOnCloseMatch(UkCopClient client) {
    VerificationResult r = client.verify(new PayeeCheckRequest(
        SandboxScenarios.PERSONAL, "Jonathon Smith", AccountType.PERSONAL));
    assertEquals(CheckOutcome.CLOSE_MATCH, r.outcome());
    assertEquals(Optional.of("Jonathan Smith"), r.accountName());
  }

  @Test
  void showsUnableToCheckWhenTheBankIsDown(PayeeMatchSandbox sandbox, UkCopClient client) {
    sandbox.fault(SandboxScenarios.PERSONAL, Fault.status(503));
    // ...
  }
}
```

- On a static field, one sandbox serves the whole class. On an instance field, each test gets its
  own.
- Test methods can take the `PayeeMatchSandbox` or a ready `UkCopClient` as parameters.
- Faults set with `sandbox.fault(...)` and the recorded checks are cleared after each test.
- `sandbox.checks()` lists the checks the sandbox answered, without names, for assertions such as
  "exactly one check was sent".

For your own client instead of `UkCopClient`, the sandbox gives you everything it needs:

| Method | What it gives |
|---|---|
| `checkUri()`, `tokenUri()` | The endpoints |
| `httpClient()` | A JDK `HttpClient` with the client certificate and the sandbox CA |
| `pki()` | The CA, server and client certificates, and the message signing keys |
| `pki().clientTls()` | The TLS context for your own HTTP client |
| `pki().requesterSigning()` | `MessageSigning` with the requester key, checking the sandbox key |
| `tokenProvider(http)` | A token provider for the sandbox's token endpoint |
| `directory()` | A `ParticipantDirectory` routing the sandbox's sort codes to it |
| `clientBuilder(codec)` | A `UkCopClient.Builder` with all of the above set |

## On its own, or in Docker

`VERSION` in the jar names below is the version you built (the one in the POM).

```
mvn -pl payee-match-sandbox -am package -DskipTests
java -cp "payee-match-sandbox/target/payee-match-sandbox-VERSION.jar:payee-match-sandbox/target/lib/*" \
  com.khatechlabs.payeematch.sandbox.Main
```

On Windows, separate the two classpath entries with `;` instead of `:`. The jar has no
`Class-Path` entry of its own, so it never pulls `lib/` onto another application's classpath.

| Option | Default | Meaning |
|---|---|---|
| `--port N` | 8443 | Port to listen on |
| `--bind HOST` | 127.0.0.1 | Address to listen on |
| `--public-host HOST` | bind address | Host name in the addresses it reports |
| `--server-name NAME` | | Extra name in the server certificate; repeatable |
| `--transport T` | mutual-tls | `mutual-tls`, `tls`, or `http` |
| `--no-signing` | | Do not sign answers or require signed requests |
| `--accounts FILE` | standard accounts | Accounts CSV to hold instead |
| `--eu-accounts FILE` | standard EU accounts | EU accounts CSV to hold instead |
| `--eu-character-agreement` | off | agree with the sandbox EU requester to exchange characters beyond basic Latin |
| `--out DIR` | sandbox-out | Where to write the generated files |

It writes these files to the output folder:

| File | Contents |
|---|---|
| `ca.crt` | CA that issued the server and client certificates; trust it |
| `client.crt`, `client.key` | Client certificate and key for mutual TLS |
| `requester-signing.key` | Key for signing requests and token assertions (ES256) |
| `responder-signing.pub` | Public key for checking the sandbox's answers |
| `server.crt` | The sandbox's server certificate |
| `accounts.csv` | Every account the sandbox holds |
| `eu-accounts.csv` | Every EU account the sandbox holds |
| `sandbox.properties` | Endpoints, client id, key ids, signature header, EU BICs and PSD2 identifier |

The keys and certificates are new on every start.

Docker (the Dockerfile is in `payee-match-sandbox/`):

```
mvn -pl payee-match-sandbox -am package -DskipTests
docker build -t payee-match-sandbox payee-match-sandbox
docker run --rm -p 8443:8443 -v "$PWD/sandbox-out:/sandbox/out" payee-match-sandbox
```

To reach it under another host name, for example from another container, add
`--server-name sandbox --public-host sandbox` after the image name.

For a quick look with curl, use plain HTTP without signatures:

```
java -cp "payee-match-sandbox/target/payee-match-sandbox-VERSION.jar:payee-match-sandbox/target/lib/*" \
  com.khatechlabs.payeematch.sandbox.Main --transport http --no-signing --port 8080
curl -X POST http://127.0.0.1:8080/payee-match/uk/cop \
  -d '{"sortCode":"112233","accountNumber":"10000001","name":"Jonathon Smith","accountType":"PERSONAL"}'
{"outcome":"CLOSE_MATCH","reasonCode":"MBAM","accountName":"Jonathan Smith"}
```

## Security

With the default `mutual-tls` transport:

1. The requester connects with its client certificate. Connections without one are refused.
2. It gets an access token from `POST /token`: client credentials grant, authenticated with a
   client assertion (`private_key_jwt`) signed by the requester signing key, key id
   `sandbox-requester`, client id `sandbox-requester`. The assertion's audience must end in
   `/token`. Tokens last 5 minutes and work only with the certificate they were issued over.
3. It signs the request body with a detached JWS (`x-jws-signature`) and the requester signing key.
4. The sandbox checks the certificate, token, signature and replay, then answers with a body
   signed by its own key, key id `sandbox-responder`.

To use your own keys, register them with `PayeeMatchSandbox.builder().requester(clientId, kid,
publicKey)`. Mutual TLS still needs a client certificate from the sandbox CA.

## Scenario accounts

Sort code `11-22-33` is the sandbox bank, and `11-22-44` the sandbox building society. Sort code
`11-22-99` is in the sandbox's directory but not served, so it answers SCNS. The constants are in
`SandboxScenarios`.

| Constant | Account | Holder | Try | Answer |
|---|---|---|---|---|
| `PERSONAL` | 11-22-33 10000001 | Jonathan Smith, personal | Jonathan Smith | MATCH |
| | | | Jonathon Smith | CLOSE_MATCH, MBAM, name returned |
| | | | Jonathan Smith as business | CLOSE_MATCH, PANM |
| | | | Peter Jackson | NO_MATCH, ANNM |
| `JOINT` | 11-22-33 10000002 | Sarah Jones and David Jones, personal | Sarah Jones and David Jones | MATCH |
| `BUSINESS` | 11-22-33 10000003 | Acme Trading Ltd | Acme Trading Limited | MATCH |
| `TRADING_AS` | 11-22-33 10000004 | Priya Patel t/a Patel Plumbing, business | Priya Patel | MATCH |
| | | | Patel Plumbing | CLOSE_MATCH, MBAM |
| `OPTED_OUT` | 11-22-33 10000005 | Jane Doe, opted out | any | NO_MATCH, OPTO |
| `CLOSED` | 11-22-33 10000006 | Robert Brown, closed | any | NO_MATCH, AC01 |
| `SWITCHED` | 11-22-33 10000007 | Emily Clark, switched | any | NO_MATCH, CASS |
| `NOT_SUPPORTED` | 11-22-33 10000008 | Northern Savings Pool | any | NO_MATCH, ACNS |
| `CHARITY` | 11-22-33 10000009 | Harbour Community Trust, business | Harbour Community Trust | MATCH |
| `UNKNOWN` | 11-22-33 19999999 | none | any | NO_MATCH, AC01 |
| `ROLL_NUMBER` | 11-22-44 20000001, roll number ABC/123456 | Michael Green | Michael Green | MATCH |
| | same, without or with another roll number | | Michael Green | NO_MATCH, IVCR |

The answers come from the matcher's default settings with the UK rule pack, so they change only if
those do.

The remaining accounts, 11-22-33 30000001 to 30000280, are generated: about half single personal
accounts, and the rest joint, company, sole trader with a trading name, opted-out, closed and
switched accounts. They are the same on every run. `accounts.csv` lists them all.

## Faults

These accounts on 11-22-33 always fail:

| Constant | Account | What happens | `UkCopClient` result |
|---|---|---|---|
| `FAULT_TIMEOUT` | 90000001 | Answers after 10 seconds | TIMEOUT |
| `FAULT_SERVER_ERROR` | 90000002 | HTTP 500 | RESPONDER_ERROR |
| `FAULT_UNAVAILABLE` | 90000003 | HTTP 503, `Retry-After: 1` | RESPONDER_ERROR |
| `FAULT_RATE_LIMITED` | 90000004 | HTTP 429, `Retry-After: 1` | RATE_LIMITED |
| `FAULT_MALFORMED` | 90000005 | 200 with a signed body that is not JSON | INVALID_RESPONSE |
| `FAULT_BAD_SIGNATURE` | 90000006 | Normal answer, signature over another body | INVALID_SIGNATURE |
| `FAULT_CONNECTION_CLOSED` | 90000007 | Connection closed without an answer | CONNECTION_FAILED |
| `FAULT_SLOW` | 90000008 | Normal answer for Oliver Taylor after 1 second | MATCH |

Other faults:

```java
PayeeMatchSandbox.builder()
    .fault(account, Fault.delay(Duration.ofSeconds(2)))      // always, for this account
    .latency(Duration.ofMillis(50), Duration.ofMillis(300))  // before every check
    .randomFault(0.05, Fault.status(503))                    // 5% of all other checks
    .seed(42)                                                // same random choices every run
    .noStandardFaults()                                      // FAULT_ accounts answer normally
    .start();

sandbox.fault(account, Fault.closeConnection());             // until reset() or the test ends
```

## Your own accounts

```java
SandboxAccounts mine = SandboxAccounts.fromCsv(Files.newBufferedReader(Path.of("accounts.csv")));
PayeeMatchSandbox.builder().accounts(mine).start();

// or add to the standard ones
PayeeMatchSandbox.builder()
    .accounts(SandboxAccounts.standard().toBuilder()
        .add(UkAccount.of("11-22-33", "40000001"),
            RegisteredAccount.of("Rowan Ellis", AccountType.PERSONAL), "my case")
        .build())
    .start();
```

The CSV columns are `sortCode, accountNumber, secondaryReference, name, type, status,
tradingNames, jointHolders, note`. Separate several trading names or joint holders with `|`.
Lines starting with `#` are skipped.

## EU Verification of Payee

The same sandbox also answers EU Verification of Payee requests on
`POST /vop/v1/payee-verifications`, in the EPC message format (EPC103-24), for its own set of
about 130 EU accounts. The answers come from the same `EuResponderEngine` the responder starter
uses, with the EU rule pack and the EPC matching preset; a close match returns the name in basic Latin, as the scheme requires without a character agreement.

```java
@Test
void warnsOnCloseMatch(EpcVopClient client) {
  EuVerificationResult r = client.verify(
      EuPayeeCheck.name(SandboxEuScenarios.PERSONAL, "Jurgen Mueler"));
  assertEquals(Optional.of(VopMatchCode.CMTC), r.code());
  assertEquals(Optional.of("Jurgen Muller"), r.matchedName());
}
```

Test methods can take a ready `EpcVopClient`. For your own client, the sandbox gives:

| Method | What it is |
|---|---|
| `euCheckUri()` | The EU endpoint |
| `euDirectory()` | An `EpcDirectory` listing the sandbox PSP (with its endpoint and the schemes `LEI` and `TXID`) and the sandbox requester |
| `euBicResolver()` | An `IbanBicResolver` for the sandbox's IBANs |
| `httpClient()` | An `HttpClient` with the requester certificate, which carries the PSD2 identifier `PSDXX-SBX-REQUESTER` |
| `euClientBuilder()` | An `EpcVopClient.Builder` with all of the above set, requesting BIC `SBRQDEF0XXX` |

Requests must name the sandbox requester's BIC `SBRQDEF0XXX` as `requestingAgent` and the sandbox
PSP's BIC `SBOXDEF0XXX` as `partyAgent`; otherwise they are refused with `CLIENT_INCONSISTENT`.
Register another requester with `euRequester(bic, psd2Identifier)`: its client certificate must
come from the sandbox CA and carry that identifier. With transport `tls` or `http`, no requester
is authenticated, and the sandbox acts as if the sandbox requester called.

The IBANs have the German bank code `00000001`. German bank codes never start with 0, and BICs
whose location code ends in 0 are test BICs, so none of them belongs to a real bank.

| Constant | IBAN | Account | Answer |
|---|---|---|---|
| `PERSONAL` | DE44000000010000000001 | Jürgen Müller | `MTCH` for "Juergen Mueller", `CMTC` with the name for "Jurgen Mueler" |
| `JOINT` | DE17000000010000000002 | Marie Dupont and Pierre Dupont | `MTCH` for either full name |
| `BUSINESS` | DE87000000010000000003 | Acme Handels GmbH, LEI `5299009N8OZ9BFHT6V31`, TXID `DE123456789` | `MTCH` for "Acme Handels"; codes checked after clean-up (`de 123 456 789` matches) |
| `TRADING_AS` | DE60000000010000000004 | Sofia Rossi, trading as Pasticceria Rossi | `MTCH` for the trading name |
| `GREEK` | DE33000000010000000005 | Γεώργιος Παπαδόπουλος | `MTCH` for "Georgios Papadopoulos" |
| `CLOSED` | DE06000000010000000006 | Lukas Schmidt, closed | `NOAP` |
| `UNKNOWN` | DE17000000010000000099 | not held | `NOAP` |
| `NOT_IN_SCHEME` | DE33000000090000000001 | at `SBNSDEF0XXX`, which is not in the directory | the client sends nothing: `NOT_IN_DIRECTORY` |

The EU faults match the UK ones, except that the scheme signs nothing, so there is no bad-signature
account:

| Constant | IBAN | What happens |
|---|---|---|
| `FAULT_TIMEOUT` | DE29000000010000009001 | Answers after 10 seconds |
| `FAULT_SERVER_ERROR` | DE02000000010000009002 | HTTP 500 |
| `FAULT_UNAVAILABLE` | DE72000000010000009003 | HTTP 503, `Retry-After: 1` |
| `FAULT_RATE_LIMITED` | DE45000000010000009004 | HTTP 429, `Retry-After: 1` |
| `FAULT_MALFORMED` | DE18000000010000009005 | 200 with a body that is not JSON |
| `FAULT_CONNECTION_CLOSED` | DE61000000010000009007 | Closes the connection |
| `FAULT_SLOW` | DE34000000010000009008 | Anna Becker; answers normally after 1 second |

`sandbox.fault(iban, fault)` sets a fault for any IBAN during a test. `euAccounts(...)` on the
builder, or `--eu-accounts FILE`, replaces the accounts; the CSV columns are
`iban,name,type,status,tradingNames,jointHolders,identifiers,note`, with identifiers written
`SCHEME:code` and separated by `|`, for example `LEI:5299009N8OZ9BFHT6V31|TXID:DE123456789`.

## Message format

The Confirmation of Payee message format is issued by Pay.UK to participants and is not public.
The sandbox uses its own JSON instead (see `SandboxFormat`):

```
request:  {"sortCode":"112233","accountNumber":"10000001","secondaryReference":null,
           "name":"Jonathan Smith","accountType":"PERSONAL"}
answer:   {"outcome":"MATCH","reasonCode":null,"accountName":null}
```

To test with your real messages, give the sandbox the codec you wrote for the responder:

```java
PayeeMatchSandbox.builder()
    .wireCodec(JacksonWireCodec.of(new MyCopCodec(), MyCopRequest.class, mapper))
    .start();
UkCopClient client = sandbox.clientBuilder(
    JacksonClientWireCodec.of(new MyCopCodec(), MyCopResponse.class, mapper)).build();
```
