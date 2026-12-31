package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Short forms in the UK pack, which the EU pack builds on: a close match both ways, for women's and
 * men's names and across naming traditions, without joining two different full names.
 *
 * @author Navjyot Joshi
 */
class ShortNamesTest {

  private static final PayeeMatcher UK = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();
  private static final PayeeMatcher EU = PayeeMatcher.builder().rulePack(RulePack.classpath("eu")).config(MatchConfig.epcRecommendations()).build();

  private static List<MatchResult> evaluate(String a, String b, AccountType type) {
    return List.of(UK.evaluate(MatchRequest.of(a, b, type, "GB")), UK.evaluate(MatchRequest.of(b, a, type, "GB")), EU.evaluate(MatchRequest.of(a, b, type, "FR")),
        EU.evaluate(MatchRequest.of(b, a, type, "FR")));
  }

  @ParameterizedTest
  @CsvSource({"Alex,Alexandra", "Alex,Alexander", "Sam,Samantha", "Sam,Samuel", "Chris,Christine", "Chris,Christina", "Chris,Christopher", "Pat,Patricia", "Pat,Patrick", "Charlie,Charlotte",
      "Nicky,Nicola", "Fran,Frances", "Pip,Philippa", "Nat,Natalie", "Md,Mohammed", "Mohd,Muhammad", "Md,Mohamed", "Emeka,Chukwuemeka", "Seun,Oluwaseun", "Femi,Olufemi", "Femi,Oluwafemi",
      "Tunde,Babatunde", "Kunle,Adekunle"})
  void shortFormIsACloseMatch(String shortForm, String full) {
    for (MatchResult r : evaluate(shortForm + " Taylor", full + " Taylor", AccountType.PERSONAL)) {
      assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
      assertTrue(r.reasonCodes().contains(ReasonCode.NICKNAME_MATCH), r.toString());
    }
  }

  @ParameterizedTest
  @CsvSource({"Samuel,Samantha", "Christopher,Christine", "Charles,Charlotte", "Nathaniel,Natalie", "Nicholas,Nicola", "Adekunle,Olakunle", "Md,Ahmed", "Emeka,Chukwudi"})
  void namesThatOnlyShareAShortFormAreNotNicknamesOfEachOther(String a, String b) {
    for (MatchResult r : evaluate(a + " Taylor", b + " Taylor", AccountType.PERSONAL)) {
      assertFalse(r.reasonCodes().contains(ReasonCode.NICKNAME_MATCH), r.toString());
      assertFalse(r.outcome() == MatchOutcome.MATCH, r.toString());
    }
  }

  @Test
  void univIsUniversity() {
    MatchRequest r = MatchRequest.of("Univ of Leeds", "University of Leeds", AccountType.BUSINESS, "GB");
    assertEquals(MatchOutcome.MATCH, UK.evaluate(r).outcome());
    MatchRequest eu = MatchRequest.of("Univ of Malta", "University of Malta", AccountType.BUSINESS, "MT");
    assertEquals(MatchOutcome.CLOSE_MATCH, EU.evaluate(eu).outcome());
    MatchRequest other = MatchRequest.of("Univ of Leeds", "University of York", AccountType.BUSINESS, "GB");
    assertEquals(MatchOutcome.NO_MATCH, UK.evaluate(other).outcome());
  }

  @Test
  void medIsNotReadAsMedical() {
    MatchResult r = UK.evaluate(MatchRequest.of("Riverside Med Centre", "Riverside Medical Centre", AccountType.BUSINESS, "GB"));
    assertFalse(r.reasonCodes().contains(ReasonCode.ABBREVIATION_EXPANDED), r.toString());
  }
}
