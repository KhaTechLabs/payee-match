package com.khatechlabs.payeematch.security.jws;

/**
 * A signature was missing, malformed, stale, replayed or did not verify. The message says which
 * check failed and never contains the payload.
 *
 * @author Navjyot Joshi
 */
public final class JwsVerificationException extends Exception {

  private static final long serialVersionUID = 1L;

  /** Creates the exception. */
  public JwsVerificationException(String message) {
    super(message);
  }

  JwsVerificationException(String message, Throwable cause) {
    super(message, cause);
  }
}
