package com.khatechlabs.payeematch.security.oauth;

/**
 * An access token could not be obtained. The message holds the HTTP status and the OAuth error code
 * at most; never the client assertion, the token or the response body.
 *
 * @author Navjyot Joshi
 */
public final class TokenException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  TokenException(String message) {
    super(message);
  }

  TokenException(String message, Throwable cause) {
    super(message, cause);
  }
}
