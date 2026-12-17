package com.khatechlabs.payeematch.security.oauth;

import com.nimbusds.jose.util.JSONObjectUtils;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;

/**
 * Obtains and caches an OAuth access token with the client credentials grant, authenticating with a
 * signed client assertion ({@code private_key_jwt}).
 *
 * <pre>{@code
 * HttpClient http = HttpClient.newBuilder()
 *     .sslContext(tls.context()).sslParameters(tls.parameters()).build();
 * ClientCredentialsTokenProvider tokens = ClientCredentialsTokenProvider
 *     .builder(URI.create("https://as.example/token"), assertion, http)
 *     .scope("payee-check")
 *     .build();
 * request.header("Authorization", tokens.token().authorizationHeader());
 * }</pre>
 *
 * <p>The token is reused until shortly before it expires ({@link Builder#refreshBefore}), then
 * fetched again by one caller while others wait for it. If a refresh fails while the current token
 * is still valid, the current token is returned. Call {@link #invalidate()} when a resource server
 * rejects the token. Thread-safe.
 *
 * @author Navjyot Joshi
 */
public final class ClientCredentialsTokenProvider {

  private static final String ASSERTION_TYPE =
      "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

  /** Largest token response read, in bytes; a token response is normally well under 4 KB. */
  static final int MAX_RESPONSE_BYTES = 64 * 1024;

  private final URI tokenEndpoint;
  private final ClientAssertion assertion;
  private final HttpClient http;
  private final String scope;
  private final Duration refreshBefore;
  private final Duration timeout;
  private final Clock clock;

  private volatile AccessToken current;

  private ClientCredentialsTokenProvider(Builder b) {
    this.tokenEndpoint = b.tokenEndpoint;
    this.assertion = b.assertion;
    this.http = b.http;
    this.scope = b.scope;
    this.refreshBefore = b.refreshBefore;
    this.timeout = b.timeout;
    this.clock = b.clock;
  }

  /** Starts a builder. */
  public static Builder builder(URI tokenEndpoint, ClientAssertion assertion, HttpClient http) {
    return new Builder(tokenEndpoint, assertion, http);
  }

  /**
   * A valid token, from the cache when possible.
   *
   * @throws TokenException if no valid token can be obtained
   */
  public AccessToken token() {
    AccessToken t = current;
    if (t != null && isFresh(t)) {
      return t;
    }
    synchronized (this) {
      t = current;
      if (t != null && isFresh(t)) {
        return t;
      }
      try {
        AccessToken fetched = fetch();
        current = fetched;
        return fetched;
      } catch (TokenException e) {
        if (t != null && clock.instant().isBefore(t.expiresAt())) {
          return t;
        }
        throw e;
      }
    }
  }

  /** Forgets the cached token, so the next call fetches a new one. */
  public void invalidate() {
    current = null;
  }

  private boolean isFresh(AccessToken t) {
    return clock.instant().isBefore(t.expiresAt().minus(refreshBefore));
  }

  private AccessToken fetch() {
    Map<String, String> form = new LinkedHashMap<>();
    form.put("grant_type", "client_credentials");
    form.put("client_assertion_type", ASSERTION_TYPE);
    form.put("client_assertion", assertion.create());
    if (scope != null) {
      form.put("scope", scope);
    }
    HttpRequest request =
        HttpRequest.newBuilder(tokenEndpoint)
            .timeout(timeout)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(encode(form)))
            .build();
    Instant requested = clock.instant();
    HttpResponse<InputStream> response;
    byte[] raw;
    try {
      response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
      try (InputStream in = response.body()) {
        raw = in.readNBytes(MAX_RESPONSE_BYTES + 1);
      }
    } catch (IOException e) {
      throw new TokenException("Token endpoint could not be reached", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new TokenException("Interrupted while requesting a token", e);
    }
    if (raw.length > MAX_RESPONSE_BYTES) {
      throw new TokenException("Token response is too large (HTTP " + response.statusCode() + ")");
    }
    Map<String, Object> body;
    try {
      body = JSONObjectUtils.parse(new String(raw, StandardCharsets.UTF_8));
    } catch (ParseException e) {
      throw new TokenException("Token response is not JSON (HTTP " + response.statusCode() + ")");
    }
    if (response.statusCode() != 200) {
      Object error = body.get("error");
      throw new TokenException(
          "Token request failed: HTTP "
              + response.statusCode()
              + (error instanceof String s ? " " + safe(s) : ""));
    }
    Object value = body.get("access_token");
    Object type = body.get("token_type");
    Object expiresIn = body.get("expires_in");
    if (!(value instanceof String token) || token.isEmpty()) {
      throw new TokenException("Token response has no access_token");
    }
    if (!(type instanceof String t) || !"bearer".equalsIgnoreCase(t)) {
      throw new TokenException("Token response is not a bearer token");
    }
    if (!(expiresIn instanceof Number seconds) || seconds.longValue() <= 0) {
      throw new TokenException("Token response has no valid expires_in");
    }
    return new AccessToken(token, requested.plusSeconds(seconds.longValue()));
  }

  /** Keeps only a short OAuth error code, never free text from the server. */
  private static String safe(String error) {
    return error.matches("[A-Za-z0-9_.-]{1,64}") ? error : "(unrecognised error)";
  }

  private static String encode(Map<String, String> form) {
    StringJoiner joiner = new StringJoiner("&");
    for (Map.Entry<String, String> e : form.entrySet()) {
      joiner.add(
          URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)
              + "="
              + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
    }
    return joiner.toString();
  }

  /** Builder for {@link ClientCredentialsTokenProvider}. */
  public static final class Builder {
    private final URI tokenEndpoint;
    private final ClientAssertion assertion;
    private final HttpClient http;
    private String scope;
    private Duration refreshBefore = Duration.ofSeconds(60);
    private Duration timeout = Duration.ofSeconds(5);
    private Clock clock = Clock.systemUTC();

    private Builder(URI tokenEndpoint, ClientAssertion assertion, HttpClient http) {
      if (tokenEndpoint == null || assertion == null || http == null) {
        throw new IllegalArgumentException(
            "token endpoint, assertion and HTTP client are required");
      }
      if (!"https".equalsIgnoreCase(tokenEndpoint.getScheme()) && !isLoopback(tokenEndpoint)) {
        throw new IllegalArgumentException("token endpoint must use https");
      }
      this.tokenEndpoint = tokenEndpoint;
      this.assertion = assertion;
      this.http = http;
    }

    private static boolean isLoopback(URI uri) {
      String host = uri.getHost();
      return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
    }

    /** Scope to request; none by default. */
    public Builder scope(String value) {
      this.scope = value;
      return this;
    }

    /**
     * How long before expiry a new token is fetched; default 60 seconds. Covers clock differences
     * and in-flight requests.
     */
    public Builder refreshBefore(Duration value) {
      this.refreshBefore = value;
      return this;
    }

    /** Timeout for the token request; default 5 seconds. */
    public Builder timeout(Duration value) {
      this.timeout = value;
      return this;
    }

    /** Clock for expiry checks; for tests. */
    public Builder clock(Clock value) {
      this.clock = value;
      return this;
    }

    /** Builds the provider. */
    public ClientCredentialsTokenProvider build() {
      return new ClientCredentialsTokenProvider(this);
    }
  }
}
