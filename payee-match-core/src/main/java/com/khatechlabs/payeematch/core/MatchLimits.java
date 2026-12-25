package com.khatechlabs.payeematch.core;

/**
 * Upper bounds on request size, so a hostile or corrupt request cannot consume unbounded time or
 * memory. Matching cost grows with the product of words per name, candidate names and holders, so
 * each factor is bounded. A request over a limit is rejected with {@link
 * RequestLimitExceededException} before any matching work starts.
 *
 * @param maxNameLength maximum characters in any single name
 * @param maxTokens maximum words in any single name
 * @param maxListSize maximum entries in each of the trading-name and joint-holder lists, and
 *     maximum joint holders parsed out of a single name
 *
 * @author Navjyot Joshi
 */
public record MatchLimits(int maxNameLength, int maxTokens, int maxListSize) {

  /** Defaults: 256 characters, 32 words per name, 8 entries per list. */
  public static final MatchLimits DEFAULT = new MatchLimits(256, 32, 8);

  /** Validates the limits. */
  public MatchLimits {
    if (maxNameLength < 1 || maxTokens < 1 || maxListSize < 0) {
      throw new IllegalArgumentException(
          "maxNameLength and maxTokens must be >= 1 and maxListSize >= 0");
    }
  }
}
