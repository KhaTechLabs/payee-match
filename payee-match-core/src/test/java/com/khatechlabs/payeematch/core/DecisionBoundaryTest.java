package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Exact edges of the decision: scores on a threshold, clamping, choosing between candidates, and
 * the word-level rules at their length limits. Written to close gaps found by mutation testing.
 *
 * @author Navjyot Joshi
 */
class DecisionBoundaryTest {

  private static final RulePack UK = RulePack.classpath("uk");

  /** Three business words against two: weighted Dice 2 * 2 / (3 + 2), exactly 0.8. */
  private static final MatchRequest SCORE_0_8 =
      MatchRequest.of(
          "Quantum Construction Verification", "Quantum Construction", AccountType.BUSINESS, "GB");

  private static PayeeMatcher matcher(MatchConfig config) {
    return PayeeMatcher.builder().rulePack(UK).config(config).build();
  }

  private static MatchResult person(String submitted, String registered) {
    return matcher(MatchConfig.defaults())
        .evaluate(MatchRequest.of(submitted, registered, AccountType.PERSONAL, "GB"));
  }

  // --- thresholds and clamping -------------------------------------------------------------------

  @Test
  void scoreExactlyOnTheMatchThresholdIsMatch() {
    MatchResult r = matcher(MatchConfig.defaults().withThresholds(0.8, 0.5)).evaluate(SCORE_0_8);
    assertEquals(MatchOutcome.MATCH, r.outcome(), r.toString());
    assertEquals(0.8, r.score(), 1e-9);
  }

  @Test
  void scoreExactlyOnTheCloseThresholdIsCloseMatch() {
    MatchResult r = matcher(MatchConfig.defaults().withThresholds(0.9, 0.8)).evaluate(SCORE_0_8);
    assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
  }

  @Test
  void cappedScoreOnTheMatchThresholdIsReportedBelowIt() {
    // Same words, different order: raw score 1.0, capped at CLOSE_MATCH.
    MatchResult r =
        matcher(MatchConfig.defaults().withThresholds(1.0, 0.5))
            .evaluate(MatchRequest.of("Smith John", "John Smith", AccountType.PERSONAL, "GB"));
    assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
    assertTrue(r.score() < 1.0, r.toString());
  }

  @Test
  void cappedScoreOnTheCloseThresholdIsReportedBelowIt() {
    MatchConfig config =
        MatchConfig.defaults()
            .withThresholds(0.9, 0.8)
            .withUnmatchedBusinessWords(MatchOutcome.NO_MATCH);
    MatchResult r = matcher(config).evaluate(SCORE_0_8);
    assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
    assertTrue(r.score() < 0.8, r.toString());
  }

  // --- choosing between candidates
  // -----------------------------------------------------------------

  @Test
  void betterOutcomeWinsOverHigherScore() {
    // The trading name is identical (score 1.0) but capped at CLOSE_MATCH; the legal name lacks a
    // middle name (score about 0.93) and is a clean MATCH. The MATCH must win.
    MatchRequest r =
        MatchRequest.of("John Smith", "John Andrew Smith", AccountType.PERSONAL, "GB")
            .withTradingNames(List.of("John Smith"));
    MatchResult result = matcher(MatchConfig.defaults()).evaluate(r);
    assertEquals(MatchOutcome.MATCH, result.outcome(), result.toString());
    assertFalse(result.reasonCodes().contains(ReasonCode.TRADING_NAME_MATCH), result.toString());
  }

  @Test
  void withEqualOutcomesTheHigherScoreWins() {
    // Both candidates give CLOSE_MATCH: the legal name scores 6/7, the trading name 4/5.
    MatchRequest r =
        MatchRequest.of(
                "Acme Building Services",
                "Acme Building Services Group",
                AccountType.BUSINESS,
                "GB")
            .withTradingNames(List.of("Acme Building"));
    MatchResult result = matcher(MatchConfig.defaults()).evaluate(r);
    assertEquals(MatchOutcome.CLOSE_MATCH, result.outcome(), result.toString());
    assertEquals(Optional.of("Acme Building Services Group"), result.matchedName());
    assertEquals(0.8571, result.score(), 1e-4);
  }

  @Test
  void weakerPicksTheLowerOutcome() {
    assertEquals(
        MatchOutcome.CLOSE_MATCH,
        MatchOutcome.weaker(MatchOutcome.MATCH, MatchOutcome.CLOSE_MATCH));
    assertEquals(
        MatchOutcome.CLOSE_MATCH,
        MatchOutcome.weaker(MatchOutcome.CLOSE_MATCH, MatchOutcome.MATCH));
    assertEquals(
        MatchOutcome.NO_MATCH,
        MatchOutcome.weaker(MatchOutcome.CLOSE_MATCH, MatchOutcome.NO_MATCH));
    assertEquals(2, MatchOutcome.MATCH.rank());
    assertEquals(1, MatchOutcome.CLOSE_MATCH.rank());
    assertEquals(0, MatchOutcome.NO_MATCH.rank());
  }

  // --- word-level rules
  // ----------------------------------------------------------------------------

  @Test
  void initialMatchesOnEitherSideButOnlyItsOwnLetter() {
    for (String[] pair : new String[][] {{"J Smith", "John Smith"}, {"John Smith", "J Smith"}}) {
      MatchResult r = person(pair[0], pair[1]);
      assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
      assertTrue(r.reasonCodes().contains(ReasonCode.INITIAL_EXPANSION), r.toString());
    }
    MatchResult wrong = person("K Smith", "John Smith");
    assertEquals(MatchOutcome.NO_MATCH, wrong.outcome(), wrong.toString());
  }

  @Test
  void oneEditIsToleratedFromFourLetters() {
    MatchResult four = person("Anne Hill", "Anna Hill");
    assertEquals(MatchOutcome.CLOSE_MATCH, four.outcome(), four.toString());
    assertTrue(four.reasonCodes().contains(ReasonCode.EDIT_DIST_1), four.toString());

    MatchResult three = person("Jom Hill", "Jim Hill");
    assertEquals(MatchOutcome.NO_MATCH, three.outcome(), three.toString());
  }

  @Test
  void onlyATrailingHyphenatedGroupIsACompoundSurname() {
    MatchResult missingSurname = person("Anna", "Anna Smith");
    assertFalse(
        missingSurname.reasonCodes().contains(ReasonCode.COMPOUND_SURNAME_PARTIAL),
        missingSurname.toString());

    MatchResult hyphenatedGivenName = person("Mary Watson", "Mary-Jane Watson");
    assertFalse(
        hyphenatedGivenName.reasonCodes().contains(ReasonCode.COMPOUND_SURNAME_PARTIAL),
        hyphenatedGivenName.toString());
  }

  @Test
  void nameMadeOnlyOfATitleLegalFormOrNoiseWordStillMatchesItself() {
    assertEquals(MatchOutcome.MATCH, person("Dr", "Dr").outcome());
    for (String name : new String[] {"Limited", "The"}) {
      MatchResult r =
          matcher(MatchConfig.defaults())
              .evaluate(MatchRequest.of(name, name, AccountType.BUSINESS, "GB"));
      assertEquals(MatchOutcome.MATCH, r.outcome(), name + " -> " + r);
    }
  }
}
