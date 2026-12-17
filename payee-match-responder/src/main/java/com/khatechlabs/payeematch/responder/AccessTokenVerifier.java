package com.khatechlabs.payeematch.responder;

import java.security.cert.X509Certificate;
import java.util.Optional;

/**
 * Checks the access token on a request in {@code direct} mode, where the responder faces requesters
 * itself. Institutions usually delegate to the authorisation server that issued the token, for
 * example by validating a signed JWT or calling an introspection endpoint.
 *
 * <p>The client certificate of the mutual TLS connection is passed in so the implementation can
 * check that the token was issued to that certificate (RFC 8705), as open banking schemes require.
 *
 * <p>Implementations must be thread-safe and fast; they run on every request.
 *
 * @author Navjyot Joshi
 */
@FunctionalInterface
public interface AccessTokenVerifier {

  /**
   * The identifier of the client the token was issued to, or empty if the token is not valid for
   * this API or not bound to {@code clientCertificate}.
   */
  Optional<String> verify(String token, X509Certificate clientCertificate);
}
