# Transport and message security

These classes are published inside `payee-match-responder` and `payee-match-requester`, not as an artifact of their own. They hold the plumbing scheme connections need: mutual TLS, OAuth access tokens
with a signed client assertion, and detached message signatures. They have one runtime dependency,
[Nimbus JOSE+JWT](https://connect2id.com/products/nimbus-jose-jwt) (Apache-2.0), which brings no
further libraries.

```xml
<dependency>
  <groupId>com.khatechlabs</groupId>
  <artifactId>payee-match-requester</artifactId>
  <version>VERSION</version>
</dependency>
```

Header names, claim values and certificate profiles a scheme requires come from that scheme's own
specification, so they are settings here, not built in.

## Mutual TLS

```java
TlsSetup tls = TlsContextBuilder.create()
    .pkcs12(Path.of("transport.p12"), password)     // or .pem(chain, key), or .keyStore(hsmStore, pin)
    .trustPem(Path.of("scheme-ca.pem"))             // only the scheme's authorities
    .build();

HttpClient http = HttpClient.newBuilder()
    .sslContext(tls.context())
    .sslParameters(tls.parameters())
    .build();
```

- **Trust** must be given explicitly. The JDK's default trust store is never used, because scheme
  connections should trust only the scheme's certificate authorities.
- **Protocols** are TLS 1.3 and 1.2 by default (`protocols(...)` to change).
- **Keys** can come from PKCS#12, PEM (unencrypted PKCS#8; convert other forms with
  `openssl pkcs8 -topk8 -nocrypt`) or any `KeyStore`, including a hardware security module through a
  PKCS#11 provider.
- **Servers** built from the same setup demand a client certificate
  (`requireClientCertificate(false)` to relax).

Check for certificates that expire soon from a scheduled job or health check:

```java
List<CertificateExpiry.Expiring> soon =
    CertificateExpiry.within(keyStore, Duration.ofDays(30), Clock.systemUTC());
```

## Access tokens

```java
ClientAssertion assertion = new ClientAssertion(
    signingKey, JwsAlgorithm.PS256, "kid-1", clientId, tokenEndpoint.toString(),
    Duration.ofMinutes(1), Clock.systemUTC());

ClientCredentialsTokenProvider tokens = ClientCredentialsTokenProvider
    .builder(tokenEndpoint, assertion, http)
    .scope("payee-check")
    .build();

request.header("Authorization", tokens.token().authorizationHeader());
```

- **Caching:** the token is reused until 60 seconds before it expires (`refreshBefore(...)`), then
  fetched again by one caller while others wait briefly.
- **Failures:** if a refresh fails while the current token is still valid, the current token is
  used. Call `invalidate()` when a resource server rejects a token.
- **Assertions** are signed JWTs with a fresh `jti` and a short lifetime (RFC 7523).
- **Endpoint** must be `https` (plain `http` only to the local machine, for tests).
- **Errors** report the HTTP status and OAuth error code only; never the assertion, the token or the
  response text. `AccessToken.toString()` hides the token.

## Message signatures

Detached JWS with an unencoded payload (`b64=false`, RFC 7797), as used for HTTP message signatures
in open banking schemes. Only PS256 and ES256 are accepted.

```java
DetachedJwsSigner signer = DetachedJwsSigner.builder(signingKey, JwsAlgorithm.PS256, "kid-1")
    .issuedAtHeader("http://openbanking.org.uk/iat")             // names from your scheme spec
    .criticalHeader("http://openbanking.org.uk/iss", "org-id/software-id")
    .build();
String signature = signer.sign(body);                            // header..signature

DetachedJwsVerifier verifier = DetachedJwsVerifier.builder(kid -> directory.publicKey(kid))
    .issuedAtHeader("http://openbanking.org.uk/iat")
    .requiredHeaders("http://openbanking.org.uk/iss")
    .replayCache(new InMemoryReplayCache(250_000, Clock.systemUTC()))
    .build();
VerifiedSignature v = verifier.verify(signature, body);           // throws on any failure
// Then check v.headers() against the client the TLS certificate identified.
```

The verifier rejects, among others:
- algorithms other than PS256 and ES256, including `none`, HMAC and RS256
- an encoded payload, or `b64` missing from `crit`
- critical headers it was not told about, and required headers that are missing
- unknown key identifiers
- signatures older than 5 minutes or dated in the future (30 seconds clock skew)
- the same signed content seen before, when a replay cache is set

The signer adds a random `jti` header to every signature, so the same body signed twice in one
second, for example a quick retry, still has different signed content and is not taken for a
replay. `jti` is not listed in `crit`, so receivers that do not know it ignore it. If a scheme
forbids extra headers, turn it off with `uniqueIdHeader(null)`; identical messages signed in the
same second are then rejected as replays.

`InMemoryReplayCache` suits a single instance and refuses new entries when full rather than
forgetting old ones. A full cache therefore turns every new request away, so size it for your peak:
at least the requests per second times `maxAge + clockSkew` in seconds. With the defaults, 500
requests a second need 165,000 entries, about 35 MB. The Spring Boot starter's default is 250,000.
With several instances, implement `ReplayCache` on a shared store.

The verifier also rejects signatures longer than 8 KB before parsing them, and RSA keys shorter
than 2048 bits.

### Checking who signed

The verifier proves a request was signed by the key its `kid` names, not that this key belongs to
the requester the TLS certificate and access token identified. `MessageSigning.verify` returns the
`VerifiedSignature`, so its `kid()` and `headers()` can be compared with that requester.

The responder engine does this with a `SignerCheck`, and will not start without one while it checks
signatures: `SignerCheck.keyOwner` looks the key's owner up in your scheme directory,
`SignerCheck.header` reads the participant from a signed header, and `SignerCheck.anySigner()` is
for a gateway that already makes the check. A request signed with another participant's key gets
403. See [UK responder](uk-responder.md#3-signing-keys).

When you call the verifier yourself, make the same comparison.

## Choosing per scheme

`MessageSigning` lets requester and responder code stay independent of the scheme's choice:

```java
MessageSigning uk = MessageSigning.detachedJws(signer, verifier);
MessageSigning tlsOnly = MessageSigning.none();
```

The EU Verification of Payee scheme signs nothing and uses no access tokens: it relies on mutual TLS
with eIDAS PSD2 certificates (QWACs). Use `MessageSigning.none()`, and read the requester's
certificate with `Psd2Certificate.from(certificate)` (package `security.eidas`). It returns the
PSD2 identifier (`PSDDE-BAFIN-123456`), the PSP roles, the competent authority and whether the
certificate declares itself a qualified website authentication certificate. It parses the
certificate with a small DER reader on the JDK, so this module still needs no cryptography library
at run time. The responder's `EpcClientCheck` then checks that identifier against the requesting
BIC in the EPC Directory Service; see the [EU guide](eu-verification-of-payee.md).

## What this module does not do

- Fetch keys from a scheme directory or JWKS endpoint: supply a `PublicKeyResolver`.
- Know which participant owns a key: the responder's `SignerCheck` asks your scheme directory.
- Store secrets: load keys from your key store or secret manager.
