package com.khatechlabs.payeematch.sandbox;

import com.khatechlabs.payeematch.responder.AccessTokenVerifier;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A small OAuth token endpoint: client credentials grant with {@code private_key_jwt} client
 * authentication. Tokens are opaque, last five minutes and, with mutual TLS, are bound to the
 * client certificate they were issued over.
 *
 * @author Navjyot Joshi
 */
final class TokenService implements AccessTokenVerifier {

  static final Duration LIFETIME = Duration.ofMinutes(5);
  private static final String ASSERTION_TYPE =
      "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

  /** The answer to a token request. */
  record Answer(int status, String json) {}

  private record Issued(String clientId, Optional<X509Certificate> certificate, Instant expires) {}

  private record Client(String id, PublicKey key) {}

  private final Map<String, Client> clientsByKid = new ConcurrentHashMap<>();
  private final Map<String, Issued> tokens = new ConcurrentHashMap<>();
  private final Map<String, Instant> usedAssertions = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();
  private final Clock clock;

  TokenService(Clock clock) {
    this.clock = clock;
  }

  /** Lets {@code clientId} authenticate with assertions signed by {@code key} under {@code kid}. */
  void register(String clientId, String kid, PublicKey key) {
    clientsByKid.put(kid, new Client(clientId, key));
  }

  Answer token(String form, Optional<X509Certificate> certificate) {
    Map<String, String> params = parse(form);
    if (!"client_credentials".equals(params.get("grant_type"))) {
      return error(400, "unsupported_grant_type");
    }
    if (!ASSERTION_TYPE.equals(params.get("client_assertion_type"))
        || params.get("client_assertion") == null) {
      return error(401, "invalid_client");
    }
    Optional<String> clientId = authenticate(params.get("client_assertion"));
    if (clientId.isEmpty()) {
      return error(401, "invalid_client");
    }
    byte[] bytes = new byte[24];
    random.nextBytes(bytes);
    String token = "sbx-" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    Instant now = clock.instant();
    tokens.put(token, new Issued(clientId.get(), certificate, now.plus(LIFETIME)));
    tokens.values().removeIf(t -> !now.isBefore(t.expires()));
    return new Answer(
        200,
        "{\"access_token\":\""
            + token
            + "\",\"token_type\":\"Bearer\",\"expires_in\":"
            + LIFETIME.toSeconds()
            + "}");
  }

  @Override
  public Optional<String> verify(String token, X509Certificate clientCertificate) {
    Issued issued = tokens.get(token);
    if (issued == null || !clock.instant().isBefore(issued.expires())) {
      return Optional.empty();
    }
    if (issued.certificate().isPresent() && !issued.certificate().get().equals(clientCertificate)) {
      return Optional.empty();
    }
    return Optional.of(issued.clientId());
  }

  private Optional<String> authenticate(String assertion) {
    try {
      SignedJWT jwt = SignedJWT.parse(assertion);
      String kid = jwt.getHeader().getKeyID();
      Client client = kid == null ? null : clientsByKid.get(kid);
      if (client == null) {
        return Optional.empty();
      }
      JWSAlgorithm alg = jwt.getHeader().getAlgorithm();
      JWSVerifier verifier;
      if (JWSAlgorithm.ES256.equals(alg) && client.key() instanceof ECPublicKey ec) {
        verifier = new ECDSAVerifier(ec);
      } else if (JWSAlgorithm.PS256.equals(alg) && client.key() instanceof RSAPublicKey rsa) {
        verifier = new RSASSAVerifier(rsa);
      } else {
        return Optional.empty();
      }
      if (!jwt.verify(verifier)) {
        return Optional.empty();
      }
      JWTClaimsSet claims = jwt.getJWTClaimsSet();
      Instant now = clock.instant();
      boolean valid =
          client.id().equals(claims.getIssuer())
              && client.id().equals(claims.getSubject())
              && claims.getExpirationTime() != null
              && now.isBefore(claims.getExpirationTime().toInstant())
              && claims.getJWTID() != null
              && audienceIsTokenEndpoint(claims.getAudience());
      if (!valid) {
        return Optional.empty();
      }
      usedAssertions.values().removeIf(exp -> !now.isBefore(exp));
      if (usedAssertions.putIfAbsent(
              client.id() + ":" + claims.getJWTID(), claims.getExpirationTime().toInstant())
          != null) {
        return Optional.empty();
      }
      return Optional.of(client.id());
    } catch (ParseException | JOSEException e) {
      return Optional.empty();
    }
  }

  /** The host differs between setups (localhost, a container name), so only the path is checked. */
  private static boolean audienceIsTokenEndpoint(List<String> audience) {
    if (audience == null) {
      return false;
    }
    for (String a : audience) {
      try {
        String path = URI.create(a).getPath();
        if (path != null && path.endsWith("/token")) {
          return true;
        }
      } catch (IllegalArgumentException e) {
        // Not a URI; try the next one.
      }
    }
    return false;
  }

  private static Map<String, String> parse(String form) {
    Map<String, String> out = new HashMap<>();
    for (String pair : form.split("&", -1)) {
      int eq = pair.indexOf('=');
      if (eq > 0) {
        out.put(
            URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
            URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
      }
    }
    return out;
  }

  private static Answer error(int status, String code) {
    return new Answer(status, "{\"error\":\"" + code + "\"}");
  }
}
