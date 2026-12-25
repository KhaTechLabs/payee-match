package com.khatechlabs.payeematch.core;

/**
 * Scheme-neutral verdict of a name comparison.
 *
 * @author Navjyot Joshi
 */
public enum MatchOutcome {
  /** The names are considered the same. */
  MATCH(2),
  /** The names are similar but not identical; the payer should be warned. */
  CLOSE_MATCH(1),
  /** The names are considered different. */
  NO_MATCH(0);

  private final int rank;

  MatchOutcome(int rank) {
    this.rank = rank;
  }

  /** Returns the weaker of the two outcomes. */
  static MatchOutcome weaker(MatchOutcome a, MatchOutcome b) {
    return a.rank <= b.rank ? a : b;
  }

  /** Higher is better: MATCH 2, CLOSE_MATCH 1, NO_MATCH 0. */
  int rank() {
    return rank;
  }
}
