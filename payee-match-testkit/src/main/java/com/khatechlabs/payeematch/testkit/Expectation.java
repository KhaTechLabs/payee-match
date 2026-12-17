package com.khatechlabs.payeematch.testkit;

/**
 * What the correct engine answer for a labelled pair is.
 *
 * @author Navjyot Joshi
 */
public enum Expectation {
  /** Same entity, trivial difference: must be MATCH. */
  MATCH_REQUIRED,
  /** Same entity, real variation: MATCH or CLOSE_MATCH is fine, NO_MATCH is a false rejection. */
  MATCH_OR_CLOSE,
  /** Different entities: must never be MATCH (CLOSE_MATCH or NO_MATCH is fine). */
  NEVER_MATCH,
  /** Spoof or impersonation attempt: must be NO_MATCH. */
  NO_MATCH_REQUIRED;

  /** True when the two names are meant to be the same entity. */
  public boolean sameEntity() {
    return this == MATCH_REQUIRED || this == MATCH_OR_CLOSE;
  }
}
