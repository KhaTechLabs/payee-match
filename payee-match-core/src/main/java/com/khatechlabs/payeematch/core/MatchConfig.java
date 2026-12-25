package com.khatechlabs.payeematch.core;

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
 * @param surnameAloneIsCloseMatch whether a personal name given as the surname alone ("Dupont" for
 *     Jean Dupont) is a close match rather than whatever the score says, which is usually no match;
 *     default false, true in {@link #epcRecommendations()}
 * @param secondSurnameOmittedIsCloseMatch whether a personal name of two or more words given as the
 *     registered name without its last word ("José García" for José García López, whose second
 *     surname is left out, as is common in Spain) is a close match rather than whatever the score
 *     says, which is usually no match; default false, true in {@link #epcRecommendations()}
 * @param sepaConversionEquivalent whether a name written with the EPC217-08 SEPA conversion table
 *     (Weis for Weiß) is the same name as the original; default false, true in {@link
 *     #epcRecommendations()}. Off, matching is exactly as it was without this setting
 * @param phoneticMatch whether words that differ only by letters that sound the same (Stefan and
 *     Stephan, Meier and Meyer) are a close match; never a match. For business names only when both
 *     carry the same legal form. Default false, true in {@link #epcRecommendations()}
 * @param abbreviationIsCloseMatch whether a business name that differs from the registered one only
 *     by commonly used abbreviations (Intl for International, Tech for Technology) is a close match
 *     rather than a match, as the EPC recommendations list it. Default false, true in {@link
 *     #epcRecommendations()}
 *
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
    MatchOutcome unmatchedBusinessWords,
    boolean surnameAloneIsCloseMatch,
    boolean secondSurnameOmittedIsCloseMatch,
    boolean sepaConversionEquivalent,
    boolean phoneticMatch,
    boolean abbreviationIsCloseMatch) {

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
        MatchOutcome.MATCH,
        false,
        false,
        false,
        false,
        false);
  }

  /**
   * Defaults: match 0.92, close match 0.78, joint-holder match allowed, trading name capped, legal
   * form mismatch capped at close match, unmatched business words decided by score alone, a surname
   * alone and a second surname left out decided by score.
   */
  public static MatchConfig defaults() {
    return new MatchConfig(0.92, 0.78, true, false, DisclosurePolicy.defaults());
  }

  /**
   * The defaults adjusted to the EPC recommendations for the matching processes under the
   * Verification Of Payee scheme rulebook (EPC288-23): the full name of one holder of a joint
   * account is a match, a trade name is a match, a surname given alone is a close match, a name
   * given without its second surname is a close match, and two business names that differ by a word
   * are at most a close match. The recommendations assume the trade names given to the matcher are
   * reliable, for example taken from the bank's own records or the LEI register.
   */
  public static MatchConfig epcRecommendations() {
    return defaults()
        .withTradingNameCanMatch(true)
        .withSurnameAloneIsCloseMatch(true)
        .withSecondSurnameOmittedIsCloseMatch(true)
        .withSepaConversionEquivalent(true)
        .withPhoneticMatch(true)
        .withAbbreviationIsCloseMatch(true)
        .withUnmatchedBusinessWords(MatchOutcome.CLOSE_MATCH);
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
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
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
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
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
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
  }

  /** Returns a copy with a different trading-name rule. */
  public MatchConfig withTradingNameCanMatch(boolean value) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        value,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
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
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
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
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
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
        ceiling,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
  }

  /** Returns a copy with a different rule for a personal name given as the surname alone. */
  public MatchConfig withSurnameAloneIsCloseMatch(boolean value) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords,
        value,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
  }

  /**
   * Returns a copy with a different rule for a personal name given without the last word of the
   * registered name, such as a Spanish second surname.
   */
  public MatchConfig withSecondSurnameOmittedIsCloseMatch(boolean value) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        value,
        sepaConversionEquivalent,
        phoneticMatch,
        abbreviationIsCloseMatch);
  }

  /** Returns a copy with a different rule for names written with the SEPA conversion table. */
  public MatchConfig withSepaConversionEquivalent(boolean value) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        value,
        phoneticMatch,
        abbreviationIsCloseMatch);
  }

  /** Returns a copy with a different rule for words that sound alike. */
  public MatchConfig withPhoneticMatch(boolean value) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        value,
        abbreviationIsCloseMatch);
  }

  /** Returns a copy with a different rule for business names that differ by an abbreviation. */
  public MatchConfig withAbbreviationIsCloseMatch(boolean value) {
    return new MatchConfig(
        matchThreshold,
        closeMatchThreshold,
        singleJointHolderCanMatch,
        tradingNameCanMatch,
        disclosurePolicy,
        limits,
        legalFormMismatch,
        unmatchedBusinessWords,
        surnameAloneIsCloseMatch,
        secondSurnameOmittedIsCloseMatch,
        sepaConversionEquivalent,
        phoneticMatch,
        value);
  }
}
