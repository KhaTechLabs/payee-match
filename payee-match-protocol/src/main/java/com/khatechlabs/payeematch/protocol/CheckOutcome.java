package com.khatechlabs.payeematch.protocol;

/**
 * Scheme-independent result of a payee check, as returned to the payer's institution.
 *
 * @author Navjyot Joshi
 */
public enum CheckOutcome {
  /** The name matches. */
  MATCH,
  /** The name is close; the payer should be warned. */
  CLOSE_MATCH,
  /** The name does not match, or the account cannot be confirmed. */
  NO_MATCH,
  /** The check could not be performed (for example a timeout or an outage). */
  NOT_POSSIBLE
}
