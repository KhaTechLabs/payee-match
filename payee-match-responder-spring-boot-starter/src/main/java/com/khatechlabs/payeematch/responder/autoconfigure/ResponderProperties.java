package com.khatechlabs.payeematch.responder.autoconfigure;

import com.khatechlabs.payeematch.responder.ResponderMode;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;
import org.springframework.util.unit.DataSize;

/**
 * Responder settings under {@code payeematch.responder}.
 *
 * @param enabled whether to expose the responder endpoint; default true
 * @param mode {@code direct} or {@code proxy}; required, so the security model is always a choice
 * @param path path of the endpoint; set it to the one in the scheme specification
 * @param maxBodySize largest request body accepted
 * @param lookupTimeout time budget for the account lookup
 * @param lookupThreads threads running account lookups
 * @param lookupQueue lookups that may wait for a thread before requests are turned away
 * @param proxy settings for {@code proxy} mode
 * @param signing message signatures
 * @param audit audit records
 *
 * @author Navjyot Joshi
 */
@ConfigurationProperties("payeematch.responder")
public record ResponderProperties(
    @DefaultValue("true") boolean enabled,
    ResponderMode mode,
    @DefaultValue("/payee-match/uk/cop") String path,
    @DefaultValue("16KB") DataSize maxBodySize,
    @DefaultValue("2s") Duration lookupTimeout,
    @DefaultValue("32") int lookupThreads,
    @DefaultValue("256") int lookupQueue,
    @DefaultValue Proxy proxy,
    @DefaultValue Signing signing,
    @DefaultValue Audit audit) {

  /**
   * Settings for {@code proxy} mode.
   *
   * @param clientIdHeader header in which the gateway names the requester, used for audit and rate
   *     limiting; unset if the gateway does not send one
   */
  public record Proxy(String clientIdHeader) {}

  /**
   * Message signatures: requests must carry a valid detached JWS and answers are signed. Header
   * names and values come from the scheme specification.
   *
   * @param enabled whether to verify and sign; default true
   * @param header HTTP header carrying the signature
   * @param algorithm algorithm of the responder's signing key
   * @param kid identifier of the signing key, as registered with the scheme directory
   * @param privateKey PKCS#8 PEM file with the signing key, for example {@code file:/keys/jws.pem}
   * @param issuedAtHeader JWS header with the signing time; empty to leave it out
   * @param uniqueIdHeader JWS header with a random id that makes each signed answer unique, not
   *     listed in {@code crit}; empty to leave it out
   * @param criticalHeaders further fixed headers on signed answers, listed in {@code crit}
   * @param requiredHeaders headers every request signature must carry in {@code crit}
   * @param optionalHeaders further critical headers that request signatures may carry
   * @param type {@code typ} header on signed answers, if any
   * @param allowedAlgorithms algorithms accepted on requests; default PS256 and ES256
   * @param maxAge how old a request signature may be
   * @param clockSkew tolerated clock difference
   * @param replayCacheSize signatures remembered to reject replays; at least the peak requests per
   *     second times {@code maxAge + clockSkew} in seconds, or new requests are refused
   * @param anySigner accept a valid signature from any known key, without checking that the key
   *     belongs to the requester; only for a gateway in front that makes this check. Default false:
   *     a {@code SignerCheck} bean is then required
   */
  public record Signing(
      @DefaultValue("true") boolean enabled,
      @DefaultValue("x-jws-signature") String header,
      @DefaultValue("PS256") JwsAlgorithm algorithm,
      String kid,
      Resource privateKey,
      @DefaultValue("iat") String issuedAtHeader,
      @DefaultValue("jti") String uniqueIdHeader,
      Map<String, String> criticalHeaders,
      List<String> requiredHeaders,
      List<String> optionalHeaders,
      String type,
      List<JwsAlgorithm> allowedAlgorithms,
      @DefaultValue("5m") Duration maxAge,
      @DefaultValue("30s") Duration clockSkew,
      @DefaultValue("250000") int replayCacheSize,
      @DefaultValue("false") boolean anySigner) {

    /** Copies the collections. */
    public Signing {
      criticalHeaders = criticalHeaders == null ? Map.of() : Map.copyOf(criticalHeaders);
      requiredHeaders = requiredHeaders == null ? List.of() : List.copyOf(requiredHeaders);
      optionalHeaders = optionalHeaders == null ? List.of() : List.copyOf(optionalHeaders);
      allowedAlgorithms = allowedAlgorithms == null ? List.of() : List.copyOf(allowedAlgorithms);
    }
  }

  /**
   * Audit records.
   *
   * @param log write one line per request to the logger {@code payeematch.audit}; default true
   * @param identifierKey Base64 secret of at least 32 bytes; when set, records carry a keyed hash
   *     of the account so requests for one account can be correlated
   */
  public record Audit(@DefaultValue("true") boolean log, String identifierKey) {

    @Override
    public String toString() {
      return "Audit[log="
          + log
          + ", identifierKey="
          + (identifierKey == null ? "unset" : "***")
          + "]";
    }
  }
}
