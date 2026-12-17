package com.khatechlabs.payeematch.security.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.khatechlabs.payeematch.security.TestPki;
import com.khatechlabs.payeematch.security.TestPki.MutableClock;
import com.khatechlabs.payeematch.security.jws.JwsAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Token requests against a local authorisation server that checks the client assertion.
 *
 * @author Navjyot Joshi
 */
class ClientCredentialsTokenProviderTest {

  private static final String CLIENT = "client-123";

  private KeyPair keys;
  private HttpServer server;
  private URI endpoint;
  private MutableClock clock;
  private final AtomicInteger calls = new AtomicInteger();
  private final AtomicReference<String> reply = new AtomicReference<>();
  private final AtomicInteger status = new AtomicInteger(200);
  private final Set<String> jtis = new HashSet<>();
  private final List<String> problems = new java.util.concurrent.CopyOnWriteArrayList<>();

  @BeforeEach
  void start() throws Exception {
    keys = TestPki.rsa();
    clock = new MutableClock(Instant.now());
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/token",
        exchange -> {
          int n = calls.incrementAndGet();
          String body =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          check(body);
          byte[] out =
              reply.get().replace("{n}", String.valueOf(n)).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(status.get(), out.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(out);
          }
        });
    server.start();
    endpoint = URI.create("http://localhost:" + server.getAddress().getPort() + "/token");
    reply.set("{\"access_token\":\"token-{n}\",\"token_type\":\"Bearer\",\"expires_in\":300}");
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  /** What a real authorisation server would check; failures are collected for the test. */
  private void check(String form) {
    Map<String, String> p = new HashMap<>();
    for (String pair : form.split("&", -1)) {
      String[] kv = pair.split("=", 2);
      p.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
    }
    try {
      if (!"client_credentials".equals(p.get("grant_type"))
          || !"urn:ietf:params:oauth:client-assertion-type:jwt-bearer"
              .equals(p.get("client_assertion_type"))
          || !"payee-check".equals(p.get("scope"))) {
        problems.add("form " + p.keySet());
      }
      SignedJWT jwt = SignedJWT.parse(p.get("client_assertion"));
      if (!jwt.verify(new RSASSAVerifier((RSAPublicKey) keys.getPublic()))) {
        problems.add("signature");
      }
      JWTClaimsSet c = jwt.getJWTClaimsSet();
      if (!CLIENT.equals(c.getIssuer())
          || !CLIENT.equals(c.getSubject())
          || !c.getAudience().equals(List.of(endpoint.toString()))
          || c.getExpirationTime() == null
          || !jtis.add(c.getJWTID())) {
        problems.add("claims");
      }
    } catch (Exception e) {
      problems.add(e.toString());
    }
  }

  private ClientCredentialsTokenProvider provider() {
    ClientAssertion assertion =
        new ClientAssertion(
            keys.getPrivate(),
            JwsAlgorithm.PS256,
            "kid-1",
            CLIENT,
            endpoint.toString(),
            Duration.ofMinutes(1),
            clock);
    return ClientCredentialsTokenProvider.builder(endpoint, assertion, HttpClient.newHttpClient())
        .scope("payee-check")
        .clock(clock)
        .build();
  }

  @Test
  void tokenIsFetchedOnceAndReused() {
    ClientCredentialsTokenProvider tokens = provider();
    AccessToken first = tokens.token();
    assertEquals("token-1", first.value());
    assertEquals("Bearer token-1", first.authorizationHeader());
    assertEquals(first, tokens.token());
    assertEquals(1, calls.get());
    assertEquals(List.of(), problems);
  }

  @Test
  void tokenIsRefreshedShortlyBeforeExpiryWithAFreshAssertion() {
    ClientCredentialsTokenProvider tokens = provider();
    tokens.token();
    clock.advance(Duration.ofSeconds(230));
    assertEquals("token-1", tokens.token().value());
    clock.advance(Duration.ofSeconds(20));
    assertEquals("token-2", tokens.token().value());
    assertEquals(2, calls.get());
    assertEquals(List.of(), problems);
  }

  @Test
  void invalidateForcesANewToken() {
    ClientCredentialsTokenProvider tokens = provider();
    tokens.token();
    tokens.invalidate();
    assertEquals("token-2", tokens.token().value());
  }

  @Test
  void errorReportsStatusAndCodeOnly() {
    status.set(401);
    reply.set("{\"error\":\"invalid_client\",\"error_description\":\"secret detail\"}");
    TokenException e = assertThrows(TokenException.class, () -> provider().token());
    assertEquals("Token request failed: HTTP 401 invalid_client", e.getMessage());

    reply.set("{\"error\":\"<script>alert(1)</script>\"}");
    e = assertThrows(TokenException.class, () -> provider().token());
    assertFalse(e.getMessage().contains("script"), e.getMessage());
  }

  @Test
  void failedRefreshKeepsAStillValidToken() {
    ClientCredentialsTokenProvider tokens = provider();
    tokens.token();
    clock.advance(Duration.ofSeconds(250));
    status.set(503);
    reply.set("{\"error\":\"temporarily_unavailable\"}");
    assertEquals("token-1", tokens.token().value());
    clock.advance(Duration.ofSeconds(60));
    assertThrows(TokenException.class, tokens::token);
  }

  @Test
  void malformedResponsesAreRejected() {
    for (String bad :
        new String[] {
          "not json",
          "{\"token_type\":\"Bearer\",\"expires_in\":300}",
          "{\"access_token\":\"t\",\"token_type\":\"mac\",\"expires_in\":300}",
          "{\"access_token\":\"t\",\"token_type\":\"Bearer\"}",
          "{\"access_token\":\"t\",\"token_type\":\"Bearer\",\"expires_in\":0}"
        }) {
      reply.set(bad);
      assertThrows(TokenException.class, () -> provider().token(), bad);
    }
  }

  @Test
  void oversizedResponseIsRejectedWithoutReadingItAll() {
    String padding = "x".repeat(ClientCredentialsTokenProvider.MAX_RESPONSE_BYTES);
    reply.set(
        "{\"access_token\":\"t\",\"token_type\":\"Bearer\",\"expires_in\":300,\"pad\":\""
            + padding
            + "\"}");
    TokenException e = assertThrows(TokenException.class, () -> provider().token());
    assertEquals("Token response is too large (HTTP 200)", e.getMessage());
  }

  @Test
  void plainHttpIsRefusedExceptLocally() {
    ClientAssertion a =
        new ClientAssertion(
            keys.getPrivate(),
            JwsAlgorithm.PS256,
            "kid-1",
            CLIENT,
            "aud",
            Duration.ofMinutes(1),
            clock);
    assertThrows(
        IllegalArgumentException.class,
        () ->
            ClientCredentialsTokenProvider.builder(
                URI.create("http://as.example/token"), a, HttpClient.newHttpClient()));
  }

  @Test
  void tokenValueIsNotPrinted() {
    AccessToken t = new AccessToken("very-secret", Instant.EPOCH);
    assertFalse(t.toString().contains("very-secret"));
  }

  @Test
  void eachAssertionIsUnique() {
    ClientAssertion a =
        new ClientAssertion(
            keys.getPrivate(),
            JwsAlgorithm.PS256,
            "kid-1",
            CLIENT,
            "aud",
            Duration.ofMinutes(1),
            clock);
    assertNotEquals(a.create(), a.create());
    assertEquals(3, a.create().split("\\.", -1).length);
  }
}
