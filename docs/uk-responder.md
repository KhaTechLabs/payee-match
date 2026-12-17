# Hosting a UK Confirmation of Payee responder

`payee-match-responder-spring-boot-starter` is a Spring Boot starter that answers Confirmation of Payee requests from
other institutions. It checks the requester, verifies the message signature, looks the account up
in your systems, compares the name, and returns a signed answer with the right reason code.

You write one class that looks accounts up and one codec for the scheme's message format. The
starter does the rest.

It is optional. The answering logic is in `payee-match-responder`, which does not use Spring; the
starter only adds the Spring Boot wiring. On another framework, use `payee-match-responder`
directly (see [Without Spring](#without-spring)).

## Requirements

- Spring Boot 4.x with Spring MVC (servlet). Built and tested against Spring Boot 4.2. Your
  application's Spring Boot version is the one used.
- Java 17 or later.

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-responder-spring-boot-starter</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

The starter brings `payee-match-responder` (with `payee-match-core`, `payee-match-rules-uk`,
`payee-match-protocol` and `payee-match-security`), `spring-boot-starter-webmvc` and Jackson.

## What happens to a request

1. **Requester check.** In `direct` mode, a client certificate and a valid access token are
   required. In `proxy` mode, the gateway has already done both.
2. **Rate limiting** through your `RequestGate`, if you declare one.
3. **Size limit.** Bodies over `max-body-size` are refused.
4. **Signature.** The detached JWS on the request is checked against the exact body bytes: key,
   algorithm, signing time and replay. Then your `SignerCheck` confirms the signing key belongs to
   the requester from step 1.
5. **Decoding** with your codec.
6. **Account lookup** with your `UkAccountDirectory`, within the time budget.
7. **Name match** and the UK reason code (see [UK Confirmation of Payee](uk-confirmation-of-payee.md)).
8. **Answer.** It is encoded, signed and sent. Errors are RFC 9457 problem details, and they are
   signed too.
9. **Audit and metrics** through every `ResponderListener`.

Names and message bodies are never logged. Error details never quote the body. What your own code
logs or keeps is yours to decide: see [Logging and personal data](logging-and-personal-data.md).

## What you provide

### 1. An account directory

```java
@Component
class LedgerDirectory implements UkAccountDirectory {

  private final Ledger ledger;

  LedgerDirectory(Ledger ledger) {
    this.ledger = ledger;
  }

  @Override
  public AccountLookup find(UkAccount account) {
    if (!ledger.servesSortCode(account.sortCode().digits())) {
      return AccountLookup.sortCodeNotServed();                       // SCNS
    }
    return ledger.byNumber(account.sortCode().digits(), account.accountNumber())
        .map(a -> AccountLookup.found(new RegisteredAccount(
            a.legalName(),                                            // "Acme Ltd t/a Acme Foods" is fine
            a.isBusiness() ? AccountType.BUSINESS : AccountType.PERSONAL,
            a.optedOut() ? AccountStatus.OPTED_OUT : AccountStatus.ACTIVE,
            a.tradingNames(),
            a.jointHolders())))
        .orElse(AccountLookup.notFound());                            // AC01
  }
}
```

The lookup runs on a bounded thread pool. If it takes longer than `lookup-timeout`, it is
abandoned and the requester gets 503. If it throws, the requester gets 500 without your exception
message. Account status decides the reason code: `OPTED_OUT` gives OPTO, `SWITCHED` gives CASS,
`CLOSED` gives AC01 and `NOT_SUPPORTED` gives ACNS.

### 2. A codec for the message format

Pay.UK gives its participants the specification of the message format. It is not public, so it is
not in this library. Generate or write classes for the request and response messages, then
implement `SchemeCodec` for them in a named class:

```java
@Component
class CopCodec implements SchemeCodec<CopRequest, CopResponse> {
  // decodeRequest and encodeResponse: see docs/uk-confirmation-of-payee.md
}
```

The starter reads the message classes from the declaration and uses your application's Jackson
`JsonMapper`. If your codec is generic or the format is not JSON, declare a `WireCodec` bean instead,
for example `JacksonWireCodec.of(codec, CopRequest.class, mapper)`.

### 3. Signing keys

Requests are signed by the requester, and answers are signed by you. You need:

- a `PublicKeyResolver` bean that finds requesters' public keys by `kid`, usually from the scheme
  directory;
- your own signing key and its `kid`, set in properties (below) or given as a `DetachedJwsSigner`
  bean, for example when the key is in a hardware security module.
- a `SignerCheck` bean that ties each signing key to the requester that owns it.

A valid signature proves which key signed, not who sent the request. Without the signer check, a
participant that holds another participant's signing key could sign as them. Tie them with the
scheme directory:

```java
@Bean
SignerCheck signerCheck(SchemeDirectory directory) {
  return SignerCheck.keyOwner(kid -> directory.ownerOfKey(kid));   // participant id or empty
}
```

or with a signed header that names the participant, required in the verifier through
`signing.required-headers`:

```java
@Bean
SignerCheck signerCheck(SchemeDirectory directory) {
  return SignerCheck.header("http://openbanking.org.uk/iss", directory::participantOfIssuer);
}
```

The participant id must be the one the requester check found: the token's client id in `direct`
mode, or the `proxy.client-id-header` value in `proxy` mode. In `proxy` mode without that header,
no requester is known and every signed request is refused. If your gateway already ties keys to
requesters, set `signing.any-signer: true` instead. Startup fails when signing is on and neither is
set. A request signed with another participant's key gets 403.

### 4. In direct mode, a token verifier

```java
@Bean
AccessTokenVerifier tokens(MyAuthorisationServer auth) {
  return (token, clientCertificate) ->
      auth.introspect(token)
          .filter(t -> t.isBoundTo(clientCertificate))     // RFC 8705 certificate-bound token
          .map(t -> t.clientId());
}
```

## Choosing a mode

| | `direct` | `proxy` |
|---|---|---|
| Who terminates mutual TLS | The responder (`server.ssl.*`) | Your API gateway |
| Who checks the access token | The responder, using your `AccessTokenVerifier` | Your API gateway |
| Who checks the message signature | The responder | The responder |
| Where the requester's identity comes from | The token | A header the gateway sets (`proxy.client-id-header`) |
| What you must secure | Server TLS settings | The link from gateway to responder: mutual TLS or a private network |

Most banks already run an API gateway, and `proxy` fits that. In `proxy` mode the responder trusts
whatever reaches it, so do not expose it anywhere else.

There is no default mode. If you don't choose one, startup fails, so the security model is always a
deliberate choice.

## Configuration

```yaml
payeematch:
  responder:
    mode: proxy                       # or direct; required
    path: /payee-match/uk/cop         # set to the path in the scheme specification
    max-body-size: 16KB
    lookup-timeout: 2s
    lookup-threads: 32
    lookup-queue: 256                 # requests beyond threads + queue get 503
    proxy:
      client-id-header: x-client-id   # optional; for audit and rate limiting
    signing:
      enabled: true
      header: x-jws-signature
      algorithm: PS256                # or ES256
      kid: your-key-id
      private-key: file:/run/secrets/jws.pem      # unencrypted PKCS#8 PEM
      issued-at-header: iat           # the scheme's signing-time header
      unique-id-header: jti           # random id that makes each signature unique; empty for none
      critical-headers:               # fixed headers on your signatures, listed in crit
        "[http://example.org/iss]": your-org-id
      required-headers: []            # headers every request signature must carry
      optional-headers: []            # further critical headers requests may carry
      type: JOSE                      # optional typ header
      allowed-algorithms: [PS256, ES256]
      max-age: 5m
      clock-skew: 30s
      replay-cache-size: 250000       # peak requests a second × (max-age + clock-skew)
      any-signer: false               # true only if the gateway ties signing keys to requesters
    audit:
      log: true
      identifier-key: ${AUDIT_KEY}    # Base64, at least 32 bytes; optional

  matching:
    rule-pack: uk                     # or your own pack that extends uk
    match-threshold: 0.92             # leave unset to keep the library default
    close-match-threshold: 0.78
    disclosure:
      personal: true
      business: true
```

Matching settings you leave unset keep the library defaults, so a later release that improves a
default reaches you. To take full control, declare your own `PayeeMatcher` bean. The matcher, codec,
message signing, replay cache and engine give way to beans of the same type you declare.

For direct mode, also set up server TLS:

```yaml
server:
  ssl:
    certificate: file:/run/secrets/transport.crt
    certificate-private-key: file:/run/secrets/transport.key
    trust-certificate: file:/run/secrets/scheme-ca.pem   # only the scheme's authorities
    client-auth: need
```

Startup fails in direct mode unless `server.ssl.client-auth` is `need`.

### Several instances

The replay cache is held in memory, per instance. If you run more than one instance, declare a
`ReplayCache` bean backed by shared storage, so a request replayed to another instance is still
caught.

## Audit, metrics and health

- **Audit log.** One line per request goes to the logger `payeematch.audit`:

  ```
  check at=2026-12-14T10:15:30Z status=200 outcome=CLOSE_MATCH reason=MBAM client="bank-a" account=Xh3kP0q7Rf2mWc9LzT4aBw ms=4
  ```

  It never contains names. `account` appears only when `audit.identifier-key` is set. It is a keyed
  hash (HMAC-SHA256), because UK account numbers are few enough to reverse a plain hash. Use the
  same key on every instance and keep it secret.
- **Your own listeners.** Declare `ResponderListener` beans to send `CheckRecord`s elsewhere.
- **Metrics.** When Micrometer is present, the timer `payeematch.responder.requests` is tagged with
  `status`, `outcome` and `reason`. A shift in the mix of outcomes is an early sign of a data or
  rules problem.
- **Health.** When Spring Boot health is present, `payeeMatchResponder` reports the mode, rule
  pack, signing state and lookup pool use. It reports `OUT_OF_SERVICE` while the pool is full.

## Rate limiting

```java
@Bean
RequestGate perRequesterLimit() {
  return clientId -> limiter.tryAcquire(clientId.orElse("unknown"));
}
```

Requests turned away get 429.

## Status codes

| Status | When |
|---|---|
| 200 | Answered: MATCH, CLOSE_MATCH or NO_MATCH with its reason code |
| 400 | Body not valid for the API, invalid account, missing or invalid signature, replay |
| 401 | Direct mode: no client certificate, or no valid token |
| 403 | Signed with a key that does not belong to the requester |
| 413 | Body larger than `max-body-size` |
| 429 | Turned away by the `RequestGate` |
| 500 | Lookup failed |
| 503 | Lookup timed out, or the lookup pool is full |

Check these against the scheme specification. If it requires other codes, map them in your
gateway or wrap `ResponderEngine`.

## With Spring Security

If your application uses Spring Security, allow the responder path through its filter chain.
In direct mode, the responder checks the requester itself. In proxy mode, the gateway does.

## Without Spring

`ResponderEngine` is in `payee-match-responder`, which has no Spring dependency. Jackson and
Micrometer are optional there: add them only if you use `JacksonWireCodec` or
`MicrometerResponderListener`. Build the engine once and call it from any HTTP server:

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-responder</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

```java
ResponderEngine engine = ResponderEngine.builder(
        new UkCopResponder(matcher), directory, JacksonWireCodec.of(codec, CopRequest.class, mapper))
    .mode(ResponderMode.PROXY)
    .messageSigning(MessageSigning.detachedJws(signer, verifier))
    .signerCheck(SignerCheck.keyOwner(directory::ownerOfKey))
    .lookupExecutor(executor, Duration.ofSeconds(2))
    .listeners(List.of(new LoggingResponderListener()))
    .build();

ResponderEngine.Outbound out = engine.handle(
    ResponderEngine.Inbound.of(bodyBytes)                 // read at most engine.maxBodyBytes() + 1
        .withSignature(request.header("x-jws-signature"))
        .withAuthorization(request.header("Authorization"))
        .withClientCertificate(clientCertificate));
// write out.status(), out.contentType(), out.headers() and out.body() unchanged
```
