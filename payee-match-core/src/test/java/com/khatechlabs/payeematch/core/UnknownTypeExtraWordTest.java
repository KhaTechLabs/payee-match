package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A middle word that only one name has. In a person's name it is a middle name and weighs little; in
 * a business name it can tell two companies apart (Grand Hotel and Grand Spa Hotel). When the account
 * type is unknown it is at most a close match, unless a typed title shows that a person is meant.
 *
 * @author Navjyot Joshi
 */
class UnknownTypeExtraWordTest {

  private static final List<PayeeMatcher> MATCHERS = List.of(PayeeMatcher.builder().fallbackRulePack(RulePack.classpath("uk")).build(),
      PayeeMatcher.builder().fallbackRulePack(RulePack.classpath("eu")).config(MatchConfig.epcRecommendations()).build());

  private static void expect(MatchOutcome expected, String submitted, String registered, AccountType type) {
    for (PayeeMatcher matcher : MATCHERS) {
      MatchResult r = matcher.evaluate(MatchRequest.of(submitted, registered, type, "XX"));
      assertEquals(expected, r.outcome(), submitted + " | " + registered + " " + type + " " + r);
    }
  }

  @ParameterizedTest
  @CsvSource({"Grand Hotel,Grand Spa Hotel", "Acme Paris,Acme Trading Paris", "John Smith,John Paul Smith"})
  void wordOnOneSideOnlyIsAtMostCloseWhenTheTypeIsUnknown(String a, String b) {
    expect(MatchOutcome.CLOSE_MATCH, a, b, AccountType.UNKNOWN);
    expect(MatchOutcome.CLOSE_MATCH, b, a, AccountType.UNKNOWN);
  }

  @ParameterizedTest
  @CsvSource({"John Smith,John Paul Smith", "John Paul Smith,John Smith"})
  void middleNameStillMatchesForAPerson(String submitted, String registered) {
    expect(MatchOutcome.MATCH, submitted, registered, AccountType.PERSONAL);
    expect(MatchOutcome.MATCH, "Mr " + submitted, registered, AccountType.UNKNOWN);
  }

  @ParameterizedTest
  @CsvSource({"Grand Spa Hotel,Grand Spa Hotel", "John Paul Smith,JOHN PAUL SMITH", "Sarah Jenkins,David Jenkins & Sarah Jenkins"})
  void namesWithTheSameWordsStillMatch(String submitted, String registered) {
    expect(MatchOutcome.MATCH, submitted, registered, AccountType.UNKNOWN);
  }
}
