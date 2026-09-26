package com.khalabs.payeematch.responder.autoconfigure;

import com.khalabs.payeematch.core.DisclosurePolicy;
import com.khalabs.payeematch.core.MatchConfig;
import com.khalabs.payeematch.core.MatchOutcome;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Matching settings under {@code payeematch.matching}. Anything left unset keeps the library's
 * default (see {@link MatchConfig#defaults()}), so upgrades that improve a default reach
 * institutions that did not choose otherwise.
 *
 * @param rulePack rule pack to load from the classpath; {@code uk} by default, or the id of the
 *     institution's own pack that extends it
 * @param matchThreshold minimum score for a match
 * @param closeMatchThreshold minimum score for a close match
 * @param singleJointHolderCanMatch whether naming one holder of a joint account can match
 * @param tradingNameCanMatch whether a trading name can match, rather than at most close match
 * @param legalFormMismatch best outcome when business names carry different legal forms
 * @param unmatchedBusinessWords best outcome when a business name has an extra or missing word
 * @param surnameAloneIsCloseMatch whether a personal name given as the surname alone is a close
 *     match, as the EPC matching recommendations suggest
 * @param disclosure when the registered name is returned on a close match
 * @author Navjyot Joshi
 */
@ConfigurationProperties("payeematch.matching")
public record MatchingProperties(
    @DefaultValue("uk") String rulePack,
    Double matchThreshold,
    Double closeMatchThreshold,
    Boolean singleJointHolderCanMatch,
    Boolean tradingNameCanMatch,
    MatchOutcome legalFormMismatch,
    MatchOutcome unmatchedBusinessWords,
    Boolean surnameAloneIsCloseMatch,
    @DefaultValue Disclosure disclosure) {

  /**
   * Disclosure of the registered name on a close match, a data-protection decision for the
   * institution.
   *
   * @param personal disclose for personal accounts; default true
   * @param business disclose for business accounts; default true
   */
  public record Disclosure(Boolean personal, Boolean business) {}

  /** The library defaults with every property that is set applied on top. */
  public MatchConfig toConfig() {
    MatchConfig c = MatchConfig.defaults();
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
    return c;
  }
}
