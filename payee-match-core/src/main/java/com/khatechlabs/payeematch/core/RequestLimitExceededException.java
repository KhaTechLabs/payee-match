package com.khatechlabs.payeematch.core;

/**
 * Thrown when a request exceeds the configured {@link MatchLimits}. The message names the field and
 * the limit but never contains the submitted or registered name, because names are personal data
 * and exception messages end up in logs.
 *
 * @author Navjyot Joshi
 */
public final class RequestLimitExceededException extends IllegalArgumentException {

  private static final long serialVersionUID = 1L;

  RequestLimitExceededException(String message) {
    super(message);
  }
}
