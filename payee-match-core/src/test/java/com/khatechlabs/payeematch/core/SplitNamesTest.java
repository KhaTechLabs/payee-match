package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Names that one side writes as several words and the other as one (Abdul Rahman and Abdulrahman):
 * a close match in both directions, never a match, and never a way round another check.
 *
 * @author Navjyot Joshi
 */
class SplitNamesTest {

  private static final PayeeMatcher UK = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();
  private static final PayeeMatcher EU = PayeeMatcher.builder().rulePack(RulePack.classpath("eu")).config(MatchConfig.epcRecommendations()).build();

  private static List<MatchResult> bothPresets(String submitted, String registered, AccountType type) {
    return List.of(UK.evaluate(MatchRequest.of(submitted, registered, type, "GB")), EU.evaluate(MatchRequest.of(submitted, registered, type, "FR")));
  }

  @ParameterizedTest
  @CsvSource({"Abdul Rahman Khan,Abdulrahman Khan", "Xiao Ming Zhang,Xiaoming Zhang", "Mary Ann Smith,Maryann Smith", "Jean Pierre Martin,Jeanpierre Martin", "Oluwa Seun Ade,Oluwaseun Ade",
      "Venkata Ramana Rao,Venkataramana Rao", "Maria De Souza,Maria Desouza", "John Mc Donald,John McDonald", "Jan Van Der Berg,Jan Vanderberg", "Jan Van Der Berg,Jan Van Derberg",
      "Abdul Rahman Al Sayed,Abdulrahman Alsayed", "Abdul Rahman Alsayed,Abdulrahman Al Sayed", "Abdul Rahman Smith-Jones,Abdulrahman SmithJones", "Zhang Xiao Ming,Xiaoming Zhang",
      "José Luis García,Joseluis Garcia"})
  void personalNameSplitOnOneSideIsACloseMatchBothWays(String split, String joined) {
    for (AccountType type : List.of(AccountType.PERSONAL, AccountType.UNKNOWN)) {
      for (MatchResult r : bothPresets(split, joined, type)) {
        assertClose(r);
      }
      for (MatchResult r : bothPresets(joined, split, type)) {
        assertClose(r);
      }
    }
  }

  @ParameterizedTest
  @CsvSource({"Green Wood Ltd,Greenwood Limited", "Blue Bell Nursery,Bluebell Nursery"})
  void businessNameSplitOnOneSideIsACloseMatchBothWays(String split, String joined) {
    for (MatchResult r : bothPresets(split, joined, AccountType.BUSINESS)) {
      assertClose(r);
    }
    for (MatchResult r : bothPresets(joined, split, AccountType.BUSINESS)) {
      assertClose(r);
    }
  }

  @ParameterizedTest
  @CsvSource({"Abdul Rahman Khan,Abdulrahim Khan", "Xiao Ming Zhang,Xiaohong Zhang", "Abdul Khan,Abdulrahman Khan", "Rahman Khan,Abdulrahman Khan", "Abdul Rahman Khan,Abdulrahman Hussain",
      "Mary Ann Smith,Maryann Taylor", "Ming Xiao Zhang,Xiaoming Zhang"})
  void differentPersonStaysNoMatch(String submitted, String registered) {
    for (MatchResult r : bothPresets(submitted, registered, AccountType.PERSONAL)) {
      assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
    }
    for (MatchResult r : bothPresets(registered, submitted, AccountType.PERSONAL)) {
      assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
    }
  }

  @Test
  void joiningDoesNotHideALookalike() {
    // Cyrillic а in Rahman; a whole Cyrillic word that spells a Latin one; a capital I for l.
    for (String spoof : new String[]{"Abdul Rаhman Khan", "Abdul Rahman Khаn", "AbduI Rahman Khan"}) {
      for (MatchResult r : bothPresets(spoof, "Abdulrahman Khan", AccountType.PERSONAL)) {
        assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
      }
    }
    for (MatchResult r : bothPresets("Pay Pаl", "Paypal", AccountType.BUSINESS)) {
      assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
    }
  }

  @Test
  void legalFormRuleStillApplies() {
    PayeeMatcher strict = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).config(MatchConfig.defaults().withLegalFormMismatch(MatchOutcome.NO_MATCH)).build();
    MatchResult r = strict.evaluate(MatchRequest.of("Green Wood Ltd", "Greenwood PLC", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
  }

  @Test
  void aMatchIsNotLoweredByJoining() {
    // With a low match threshold the plain comparison already matches; joining would cap it.
    PayeeMatcher lenient = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).config(MatchConfig.defaults().withThresholds(0.5, 0.4)).build();
    MatchResult r = lenient.evaluate(MatchRequest.of("Abdul Rahman Khan", "Abdulrahman Khan", AccountType.PERSONAL, "GB"));
    assertEquals(MatchOutcome.MATCH, r.outcome(), r.toString());
  }

  @Test
  void aScoreExactlyOnTheMatchThresholdIsNotLoweredByJoining() {
    // Only Khan (weight 2) lines up, out of 1.5 + 0.5 + 2 and 1.5 + 2.
    double score = 2.0 * 2.0 / 7.5;
    PayeeMatcher onTheEdge = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).config(MatchConfig.defaults().withThresholds(score, 0.4)).build();
    MatchResult r = onTheEdge.evaluate(MatchRequest.of("Abdul Rahman Khan", "Abdulrahman Khan", AccountType.PERSONAL, "GB"));
    assertEquals(MatchOutcome.MATCH, r.outcome(), r.toString());
  }

  @Test
  void hyphenatedSpellingKeepsItsReasonCode() {
    MatchResult r = UK.evaluate(MatchRequest.of("Xiao-Ming Zhang", "Xiaoming Zhang", AccountType.PERSONAL, "GB"));
    assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
    assertTrue(r.reasonCodes().contains(ReasonCode.EDIT_DIST_1), r.toString());
    assertFalse(r.reasonCodes().contains(ReasonCode.WORD_SPACING_DIFFERENT), r.toString());
  }

  private static void assertClose(MatchResult r) {
    assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
    assertTrue(r.reasonCodes().contains(ReasonCode.WORD_SPACING_DIFFERENT), r.toString());
    assertFalse(r.reasonCodes().contains(ReasonCode.TOKENS_UNMATCHED), r.toString());
  }
}
