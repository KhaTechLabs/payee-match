# Sending UK Confirmation of Payee checks

`payee-match-requester` is the payer's side of Confirmation of Payee. It sends a check to the
institution that holds the payee's account and returns its answer, or a clear "not possible"
result when no answer can be had.

It is plain Java on the JDK's `HttpClient`. It does not need Spring, a JSON library (unless you use
`JacksonClientWireCodec`), a cache library or a resilience library.

## Requirements

- Java 17 or later.
- Optionally `tools.jackson.core:jackson-databind` 3.x, for `JacksonClientWireCodec`.

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-requester</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

## Setting it up

```java
// Mutual TLS with your transport certificate. Turn redirects off.
TlsSetup tls = TlsContextBuilder.create()
    .pem(Path.of("transport.pem"), Path.of("transport-key.pem"))
    .trustPem(Path.of("scheme-ca.pem"))
    .build();
HttpClient http = HttpClient.newBuilder()
    .sslContext(tls.context()).sslParameters(tls.parameters())
    .followRedirects(HttpClient.Redirect.NEVER)
    .build();

// Which institution serves which sort code.
ParticipantDirectory directory = CachingParticipantDirectory.builder(mySchemeDirectory).build();

// The scheme's message format: your SchemeCodec, written with Jackson.
ClientWireCodec codec =
    JacksonClientWireCodec.of(new MyCopCodec(), MyCopResponse.class, JsonMapper.builder().build());

UkCopClient client = UkCopClient.builder(http, directory, codec)
    .authorization(AuthorizationProvider.clientCredentials(p -> tokenProviderFor(p, http)))
    .messageSigning(MessageSigning.detachedJws(signer, verifier))
    .build();

VerificationResult result = client.verify(
    new PayeeCheckRequest(UkAccount.of("20-00-00", "12345678"), "Jane Doe", AccountType.PERSONAL));
```

See [Transport and message security](security.md) for the TLS setup, `ClientCredentialsTokenProvider`
and the signer and verifier.

What you provide:

| You provide | What it does |
|---|---|
| `HttpClient` | Your transport certificate and the scheme's trusted CAs. Redirects off. |
| `ParticipantDirectory` | Finds the participant (id and endpoint) for a sort code. |
| `ClientWireCodec` | Writes requests and reads answers in the scheme's format. Usually your `SchemeCodec` in a `JacksonClientWireCodec`. |
| `AuthorizationProvider` | The `Authorization` header for a participant. In CoP each responder runs its own authorisation server, so `clientCredentials` keeps one token provider per participant. |
| `MessageSigning` | Signs request bodies and checks the signature on answers. Required: pass `MessageSigning.none()` explicitly if nothing is signed. |

Your `PublicKeyResolver` decides whose signatures are trusted. Resolve only keys of the scheme's
participants.

## What happens to a check

1. **Directory.** The participant for the sort code is found. If there is none, the result is
   `NOT_POSSIBLE` with `NOT_IN_DIRECTORY`, and nothing is sent.
2. **Encoding** with your codec.
3. **Circuit breaker.** If recent calls to this participant failed, the check stops with
   `CIRCUIT_OPEN`.
4. **Request.** The body is signed and sent with the access token, an interaction id and any fixed
   headers you configured.
5. **Answer.** The signature is checked over the exact body bytes, then the body is decoded. Bodies
   over `maxResponseBytes` (64 KiB) are refused.
6. **Retries** within the deadline, as below.
7. **Listeners** are told the result.

The result is a `VerificationResult`. When the other institution answered, `failure()` is empty
and `outcome()`, `reasonCode()` and `accountName()` hold its answer. Otherwise `outcome()` is
`NOT_POSSIBLE` and `failure()` says why. Show the payer that the name could not be checked; they may
still decide to pay.

`verify` throws only for mistakes in the call itself: a non-UK account, or a request your codec
cannot write.

## Time limits and retries

| Setting | Default | Meaning |
|---|---|---|
| `attemptTimeout` | 3 s | Longest wait for one HTTP request |
| `deadline` | 5 s | Longest time for the whole check, retries included |
| `maxAttempts` | 2 | HTTP requests per check |
| `backoff` | 100 ms | First pause before a retry; doubles each time, with jitter |
| `circuitBreaker` | 5 failures, 30 s | Pause a participant after this many failures in a row |

| Answer | Retried? | Failure if it persists | Counts against the circuit breaker |
|---|---|---|---|
| Connection failure, timeout | Yes | `CONNECTION_FAILED`, `TIMEOUT` | Yes |
| 500, 502, 503, 504 | Yes, after `Retry-After` if given | `RESPONDER_ERROR` | Yes |
| 429 | Yes, after `Retry-After` if it fits in the deadline | `RATE_LIMITED` | No |
| 401, 403 | Once, after `invalidate` and with a new token | `UNAUTHORIZED` | No |
| Other 3xx, 4xx | No | `REJECTED` | No |
| Bad or missing signature | No | `INVALID_SIGNATURE` | No |
| Unreadable or too large body | No | `INVALID_RESPONSE` | No |

A name check changes nothing at the other institution, so retrying it is safe. Every attempt of one
check carries the same interaction id (`x-fapi-interaction-id` by default) and a fresh signature.

## Async and batches

`verifyAsync` runs the check on an executor and returns a `CompletableFuture`. By default the client
makes its own pool of 16 threads with room for 1,000 waiting checks. When both are full, the check
ends at once with `BUSY`. On Java 21 you can pass a virtual-thread executor with
`executor(...)`. Close the client to stop its own pool.

`verifyBatch(requests, maxConcurrent)` checks many names, at most `maxConcurrent` at a time, and
returns the results in the same order. It is meant for accounts-payable runs and bulk payment
files.

## Directory

`ParticipantDirectory` has one method: the participant for a sort code. Options:

- `StaticParticipantDirectory` holds sort codes and ranges in memory.
- `CachingParticipantDirectory` wraps a slower directory. Found participants are kept for an hour,
  sort codes without one for 5 minutes. If the directory fails, an expired answer is used for up
  to 24 hours.
- `ParticipantDirectory.fixed(participant)` sends every check to one aggregator or gateway.

For a cache shared between instances, such as Redis, implement `ParticipantDirectory` over it and
wrap that in `CachingParticipantDirectory`.

## Aggregators

To send checks through an aggregator, point `ParticipantDirectory.fixed` at it. If its API uses the
scheme's message format, nothing else changes. If it has its own API, implement `ClientWireCodec`
for it.

## Verified-pair cache

Payers often check the same payee again, for example a supplier paid every week. The verified-pair
cache reuses a recent answer for the same account, name and account type. It is off by default.

```java
VerifiedPairCache cache = VerifiedPairCache.builder(secretKeyBytes) // at least 32 random bytes
    .ttl(Duration.ofHours(24))
    .build();
UkCopClient client = UkCopClient.builder(http, directory, codec)
    .verifiedPairCache(cache)
    // ...
    .build();
```

- The cache key is an HMAC of the account, the name (with case and spacing normalised) and the
  type. The account and name are not stored as keys.
- By default only `MATCH` answers are kept. "Not possible" results are never kept.
- The cached answer can hold the registered name the other institution returned. The cache is
  therefore personal data under GDPR: keep the time to live short and document it in your records
  of processing.
- See also [Logging and personal data](logging-and-personal-data.md) for what else to keep out of your logs.
- Check that reusing answers fits the scheme rules before you turn it on.

## Listeners

`RequesterListener` is told about every finished check, for metrics and audit. The result includes
the participant, failure, attempts and elapsed time. It can also hold the registered name, so do not
log it whole. Its `toString()` leaves the name out.

## Testing your application

`MockPayeeVerificationClient` answers in memory. Give it fixed answers or failures per account, or a
real `UkCopResponder` over test accounts, so your tests see the same matching a responder would
apply.

```java
PayeeVerificationClient client = MockPayeeVerificationClient.builder()
    .responder(new UkCopResponder(matcher), testAccounts::lookup)
    .fail(UkAccount.of("40-00-00", "99999999"), VerificationFailure.TIMEOUT)
    .build();
```

## Status

The time limits, retry rules and header names above are this project's defaults, not taken from
the CoP specification, which is not public. Check them against the specification and your
scheme's service levels.
