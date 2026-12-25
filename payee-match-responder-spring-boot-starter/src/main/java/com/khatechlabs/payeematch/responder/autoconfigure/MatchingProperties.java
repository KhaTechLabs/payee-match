package com.khatechlabs.payeematch.responder.autoconfigure;

import com.khatechlabs.payeematch.core.DisclosurePolicy;
import com.khatechlabs.payeematch.core.MatchConfig;
import com.khatechlabs.payeematch.core.MatchOutcome;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Matching settings under {@code payeematch.matching}. Anything left unset keeps the library's
 * default (see {@link MatchConfig#defaults()}), so upgrades that improve a default reach
 * institutions that did not choose otherwise.
 *
 * @param rulePack rule pack to load from the classpath; by default {@code uk} for the UK endpoint
 *     and {@code eu} for the EU endpoint, or the id of the institution's own pack that extends one
 * @param matchThreshold minimum score for a match
 * @param closeMatchThreshold minimum score for a close match
 * @param singleJointHolderCanMatch whether naming one holder of a joint account can match
 * @param tradingNameCanMatch whether a trading name can match, rather than at most close match
 * @param legalFormMismatch best outcome when business names carry different legal forms
 * @param unmatchedBusinessWords best outcome when a business name has an extra or missing word
 * @param surnameAloneIsCloseMatch whether a personal name given as the surname alone is a close
 *     match, as the EPC matching recommendations suggest
 * @param secondSurnameOmittedIsCloseMatch whether a personal name given without the last word of
 *     the registered name, such as a Spanish second surname, is a close match
 * @param sepaConversionEquivalent whether a name written with the EPC217-08 SEPA conversion table
 *     (Weis for Weiß) is the same name as the original; on in the EU preset, off otherwise
 * @param phoneticMatch whether words that differ only by letters that sound the same (Stefan and
 *     Stephan) are a close match; on in the EU preset, off otherwise
 * @param abbreviationIsCloseMatch whether a business name that differs only by commonly used
 *     abbreviations (Intl for International) is a close match rather than a match, as the EPC
 *     recommendations list it; on in the EU preset, off otherwise
 * @param disclosure when the registered name is returned on a close match
 *
 * @author Navjyot Joshi
 */
@ConfigurationProperties("payeematch.matching")
public record MatchingProperties(
    String rulePack,
    Double matchThreshold,
    Double closeMatchThreshold,
    Boolean singleJointHolderCanMatch,
    Boolean tradingNameCanMatch,
    MatchOutcome legalFormMismatch,
    MatchOutcome unmatchedBusinessWords,
    Boolean surnameAloneIsCloseMatch,
    Boolean secondSurnameOmittedIsCloseMatch,
    Boolean sepaConversionEquivalent,
    Boolean phoneticMatch,
    Boolean abbreviationIsCloseMatch,
    @DefaultValue Disclosure disclosure) {

  /**
   * Disclosure of the registered name on a close match, a data-protection decision for the
   * institution.
   *
   * @param personal disclose for personal accounts; default true
   * @param business disclose for business accounts; default true
   */
  public record Disclosure(Boolean personal, Boolean business) {}

  /** The rule pack to load: the configured one, or {@code fallback}. */
  public String rulePackOr(String fallback) {
    return rulePack == null || rulePack.isBlank() ? fallback : rulePack;
  }

  /** The library defaults with every property that is set applied on top. */
  public MatchConfig toConfig() {
    return toConfig(MatchConfig.defaults());
  }

  /** {@code base} with every property that is set applied on top. */
  public MatchConfig toConfig(MatchConfig base) {
    MatchConfig c = base;
    if (matchThreshold != null || closeMatchThreshold != null) {
      c =
          c.withThresholds(
              matchThreshold == null ? c.matchThreshold() : matchThreshold,
              closeMatchThreshold == null ? c.closeMatchThreshold() : closeMatchThreshold);
    }
    if (singleJointHolderCanMatch != null) {
      c = c.withSingleJointHolderCanMatch(singleJointHolderCanMatch);
    }
    if (legalFormMismatch != null) {
      c = c.withLegalFormMismatch(legalFormMismatch);
    }
    if (unmatchedBusinessWords != null) {
      c = c.withUnmatchedBusinessWords(unmatchedBusinessWords);
    }
    DisclosurePolicy d = c.disclosurePolicy();
    if (disclosure.personal() != null || disclosure.business() != null) {
      c =
          c.withDisclosurePolicy(
              new DisclosurePolicy(
                  disclosure.personal() == null ? d.personalCloseMatch() : disclosure.personal(),
                  disclosure.business() == null ? d.businessCloseMatch() : disclosure.business()));
    }
    if (tradingNameCanMatch != null) {
      c = c.withTradingNameCanMatch(tradingNameCanMatch);
    }
    if (surnameAloneIsCloseMatch != null) {
      c = c.withSurnameAloneIsCloseMatch(surnameAloneIsCloseMatch);
    }
    if (secondSurnameOmittedIsCloseMatch != null) {
      c = c.withSecondSurnameOmittedIsCloseMatch(secondSurnameOmittedIsCloseMatch);
    }
    if (sepaConversionEquivalent != null) {
      c = c.withSepaConversionEquivalent(sepaConversionEquivalent);
    }
    if (phoneticMatch != null) {
      c = c.withPhoneticMatch(phoneticMatch);
    }
    if (abbreviationIsCloseMatch != null) {
      c = c.withAbbreviationIsCloseMatch(abbreviationIsCloseMatch);
    }
    return c;
  }
}
