package com.khatechlabs.payeematch.requester;

/**
 * Why a check ended as "not possible". The payer should be told the name could not be checked, and
 * may still choose to pay.
 *
 * @author Navjyot Joshi
 */
public enum VerificationFailure {
  /**
   * No participant serves the sort code or IBAN, or it has no endpoint; the payee's institution
   * does not take part.
   */
  NOT_IN_DIRECTORY,
  /** The participant does not check this kind of identification code. */
  NOT_SUPPORTED,
  /** The participant directory could not be read. */
  DIRECTORY_UNAVAILABLE,
  /** Recent checks to this participant failed, so it is not being called for a while. */
  CIRCUIT_OPEN,
  /** No answer within the time allowed. */
  TIMEOUT,
  /** The connection to the participant failed. */
  CONNECTION_FAILED,
  /** No access token or other credential could be obtained. */
  AUTHORIZATION_FAILED,
  /** The participant refused the credential (HTTP 401 or 403). */
  UNAUTHORIZED,
  /** The participant asked for fewer requests (HTTP 429). */
  RATE_LIMITED,
  /** The participant rejected the request (another 3xx or 4xx status). */
  REJECTED,
  /** The participant failed (HTTP 5xx). */
  RESPONDER_ERROR,
  /** The answer's signature was missing or invalid. */
  INVALID_SIGNATURE,
  /** The answer could not be read, or was too large. */
  INVALID_RESPONSE,
  /** This client had no capacity left to start the check. */
  BUSY,
  /** The calling thread was interrupted. */
  INTERRUPTED
}
