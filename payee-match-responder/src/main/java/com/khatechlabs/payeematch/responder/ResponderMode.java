package com.khatechlabs.payeematch.responder;

/**
 * How the responder is reached.
 *
 * @author Navjyot Joshi
 */
public enum ResponderMode {
  /**
   * Requesters connect to the responder itself. It requires a client certificate on every request
   * and checks the access token with an {@link AccessTokenVerifier}; the server must be set up for
   * mutual TLS ({@code server.ssl.client-auth=need}).
   */
  DIRECT,
  /**
   * An API gateway in front of the responder terminates mutual TLS and checks access tokens. The
   * responder trusts the gateway, so it must be reachable only from it: use mutual TLS or a private
   * network between the two.
   */
  PROXY
}
