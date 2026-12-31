package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A surname given alone is a close match for a person only. The last word of a business name is not
 * a surname (Hotel for Spa Hotel), so when the account type is unknown the typed name must carry a
 * title.
 *
 * @author Navjyot Joshi
 */
class SurnameAloneTest {

  private static final PayeeMatcher EPC = PayeeMatcher.builder().rulePack(RulePack.classpath("eu")).config(MatchConfig.epcRecommendations()).build();

  private static MatchResult evaluate(String submitted, String registered, AccountType type) {
    return EPC.evaluate(MatchRequest.of(submitted, registered, type, "FR"));
  }

  @ParameterizedTest
  @CsvSource({"Hotel,Spa Hotel", "Charging,EV Charging", "Repairs,PC Repairs", "Roma,AS Roma", "Martin,Boulangerie Martin", "Dupont,Jean Dupont", "Pizza,Dr Oetker Pizza"})
  void lastWordAloneIsNoMatchWhenTheTypeIsUnknown(String submitted, String registered) {
    for (AccountType type : List.of(AccountType.UNKNOWN, AccountType.BUSINESS)) {
      MatchResult r = evaluate(submitted, registered, type);
      assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
      assertEquals(Optional.empty(), r.matchedName());
      assertFalse(r.reasonCodes().contains(ReasonCode.SURNAME_ONLY), r.toString());
    }
  }

  @ParameterizedTest
  @CsvSource({"Mme Dupont,Marie Dupont", "Herr Müller,Jürgen Müller", "Mr Jones,Anna Smith-Jones"})
  void titleShowsThatAPersonIsMeantWhenTheTypeIsUnknown(String submitted, String registered) {
    for (AccountType type : List.of(AccountType.UNKNOWN, AccountType.PERSONAL)) {
      MatchResult r = evaluate(submitted, registered, type);
      assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
      assertEquals(Optional.of(registered), r.matchedName());
      assertTrue(r.reasonCodes().contains(ReasonCode.SURNAME_ONLY), r.toString());
    }
  }

  @Test
  void personalAccountNeedsNoTitle() {
    MatchResult r = evaluate("Dupont", "Jean Dupont", AccountType.PERSONAL);
    assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
    assertTrue(r.reasonCodes().contains(ReasonCode.SURNAME_ONLY), r.toString());
  }
}
