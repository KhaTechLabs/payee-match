package com.khalabs.payeematch.core;

/**
 * Tunable behaviour of a {@link PayeeMatcher}. Thresholds and policies are owned by the adopting
 * institution; the defaults are conservative starting points, not scheme-mandated values.
 *
 * @param matchThreshold minimum score for {@link MatchOutcome#MATCH}
 * @param closeMatchThreshold minimum score for {@link MatchOutcome#CLOSE_MATCH}
 * @param singleJointHolderCanMatch whether matching one holder of a joint account may yield MATCH
 * @param tradingNameCanMatch whether matching a trading name may yield MATCH instead of at most
 *     CLOSE_MATCH
 * @param disclosurePolicy when the registered name may be returned
 * @param limits bounds on request size
 * @param legalFormMismatch best outcome allowed when both business names carry a different legal
 *     form (Ltd against PLC); default CLOSE_MATCH
 * @param unmatchedBusinessWords best outcome allowed when a business name has a word the other name
 *     lacks (an extra or missing word); default MATCH, meaning only the score decides
 * @author Navjyot Joshi
 */
public record MatchConfig(
    double matchThreshold,
    double closeMatchThreshold,
    boolean singleJointHolderCanMatch,
    boolean tradingNameCanMatch,
    DisclosurePolicy disclosurePolicy,
    MatchLimits limits,
    MatchOutcome legalFormMismatch,
    MatchOutcome unmatchedBusinessWords) {

  /** Validates the configuration. */
  public MatchConfig {
    if (!(closeMatchThreshold > 0 && closeMatchThreshold < matchThreshold && matchThreshold <= 1)) {
      throw new IllegalArgumentException(
          "Thresholds must satisfy 0 < closeMatchThreshold < matchThreshold <= 1");
    }
    if (disclosurePolicy == null) {
      throw new IllegalArgumentException("disclosurePolicy must not be null");
    }
    if (limits == null) {
      throw new IllegalArgumentException("limits must not be null");
    }
    if (legalFormMismatch == null || unmatchedBusinessWords == null) {
      throw new IllegalArgumentException("outcome policies must not be null");
    }
  }

  /** Configuration with the default {@link MatchLimits} and business-name policies. */
  public MatchConfig(
      double matchThreshold,
      double closeMatchThreshold,
      boolean singleJointHolderCanMatch,
      boolean tradingNameCanMatch,
      DisclosurePolicy disclosurePolicy) {
    this(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        MatchLimits.DEFAULT);
  }

  /** Configuration with the default business-name policies. */
  public MatchConfig(
      double matchThreshold,
      double closeMatchThreshold,
      boolean singleJointHolderCanMatch,
      boolean tradingNameCanMatch,
      DisclosurePolicy disclosurePolicy,
      MatchLimits limits) {
    this(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        MatchOutcome.CLOSE_MATCH,
        MatchOutcome.MATCH);
  }

  /**
   * Defaults: match 0.92, close match 0.78, joint-holder match allowed, trading name capped, legal
   * form mismatch capped at close match, unmatched business words decided by score alone.
   */
  public static MatchConfig defaults() {
    return new MatchConfig(0.92, 0.78, true, false, DisclosurePolicy.defaults());
  }

  /** Returns a copy with different thresholds. */
  public MatchConfig withThresholds(double match, double closeMatch) {
    return new MatchConfig(
        match,
        closeMatch,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords);
  }

  /** Returns a copy with a different disclosure policy. */
  public MatchConfig withDisclosurePolicy(DisclosurePolicy policy) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        policy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords);
  }

  /** Returns a copy with a different joint-holder rule. */
  public MatchConfig withSingleJointHolderCanMatch(boolean value) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        value,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords);
  }

  /** Returns a copy with different request-size limits. */
  public MatchConfig withLimits(MatchLimits value) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        value,
        legalFormMismatch,
        unmatchedBusinessWords);
  }

  /** Returns a copy with a different cap for differing legal forms (Ltd against PLC). */
  public MatchConfig withLegalFormMismatch(MatchOutcome ceiling) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        ceiling,
        unmatchedBusinessWords);
  }

  /** Returns a copy with a different cap for extra or missing words in business names. */
  public MatchConfig withUnmatchedBusinessWords(MatchOutcome ceiling) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        ceiling);
  }
}
