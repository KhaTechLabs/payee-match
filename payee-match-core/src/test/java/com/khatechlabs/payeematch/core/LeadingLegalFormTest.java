package com.khatechlabs.payeematch.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Legal forms written before the name (SARL Boulangerie Martin, UAB Baltic Foods), and the ordinary
 * names that only look as if they had one.
 *
 * @author Navjyot Joshi
 */
class LeadingLegalFormTest {

  private static final RulePack PACK = RulePack.classpath("eu");
  private static final List<MatchConfig> CONFIGS = List.of(MatchConfig.defaults(), MatchConfig.epcRecommendations());

  private static MatchResult evaluate(MatchConfig config, String submitted, String registered, AccountType type) {
    return PayeeMatcher.builder().rulePack(PACK).config(config).build().evaluate(MatchRequest.of(submitted, registered, type, "FR"));
  }

  private static void both(String a, String b, MatchOutcome expected) {
    for (MatchConfig config : CONFIGS) {
      for (AccountType type : List.of(AccountType.BUSINESS, AccountType.UNKNOWN)) {
        assertEquals(expected, evaluate(config, a, b, type).outcome(), a + " | " + b + " " + type);
        assertEquals(expected, evaluate(config, b, a, type).outcome(), b + " | " + a + " " + type);
      }
    }
  }

  @ParameterizedTest
  @CsvSource({"SARL Boulangerie Martin,Boulangerie Martin", "S.à r.l. Boulangerie Martin,Boulangerie Martin", "SARL Dupont,Dupont", "EURL Dupont,Dupont SARL", "SASU Dupont,Dupont",
      "Société à responsabilité limitée Dupont,SARL Dupont", "SARL Boulangerie Martin,Boulangerie Martin SARL", "SAS Boulangerie Martin,Boulangerie Martin S.A.S.", "S.A. Dupont,Dupont SA",
      "S.r.l. Rossi,Rossi SRL", "UAB Baltic Foods,Baltic Foods UAB", "SIA Baltic Foods,Baltic Foods SIA", "OÜ Kaubamaja,Kaubamaja OÜ"})
  void leadingFormIsReadLikeATrailingOne(String a, String b) {
    both(a, b, MatchOutcome.MATCH);
    MatchResult r = evaluate(CONFIGS.get(0), a, b, AccountType.BUSINESS);
    assertTrue(r.reasonCodes().contains(ReasonCode.SUFFIX_NORMALIZED), r.toString());
    assertFalse(r.reasonCodes().contains(ReasonCode.TOKENS_UNMATCHED), r.toString());
  }

  @ParameterizedTest
  @CsvSource({"SA Dupont,Dupont", "SAS Institute,Institute", "S.r.l. Rossi,Rossi", "UAB Baltica,Baltica", "SIA Engineering,Engineering Ltd"})
  void shortFormThatMayBePartOfTheNameIsAtMostClose(String a, String b) {
    both(a, b, MatchOutcome.CLOSE_MATCH);
  }

  @ParameterizedTest
  @CsvSource({"SAS Boulangerie Martin,SARL Boulangerie Martin", "SARL Dupont,Dupont SA", "SARL Dupond,Dupont"})
  void differentFormOrTypoIsClose(String a, String b) {
    both(a, b, MatchOutcome.CLOSE_MATCH);
  }

  @ParameterizedTest
  @CsvSource({"SIA Engineering,SIA Engineering Ltd", "SAS Institute,SAS Institute SAS", "SAS Institute,SAS Institute GmbH", "SARL Dupont,SARL Dupont"})
  void aNameThatAlreadyMatchedStillMatches(String a, String b) {
    both(a, b, MatchOutcome.MATCH);
  }

  @ParameterizedTest
  @CsvSource({"EV Charging,Charging", "PC Repairs,Repairs", "Spa Hotel,Hotel", "AS Roma,Roma", "CV Writing,Writing", "Limited Editions,Editions", "SARL Dupont,SARL Martin", "SARL Dupont,Martin",
      "SA Dupont,SA Martin"})
  void otherNamesStayNoMatch(String a, String b) {
    // Business accounts only: with an unknown type the EPC preset also reads "Hotel" as a surname alone.
    for (MatchConfig config : CONFIGS) {
      assertEquals(MatchOutcome.NO_MATCH, evaluate(config, a, b, AccountType.BUSINESS).outcome(), a + " | " + b);
      assertEquals(MatchOutcome.NO_MATCH, evaluate(config, b, a, AccountType.BUSINESS).outcome(), b + " | " + a);
    }
  }

  @Test
  void personalNamesAreUntouched() {
    for (MatchConfig config : CONFIGS) {
      MatchResult r = evaluate(config, "Sa Nguyen", "Nguyen Sa", AccountType.PERSONAL);
      assertEquals(MatchOutcome.CLOSE_MATCH, r.outcome(), r.toString());
      assertTrue(r.reasonCodes().contains(ReasonCode.WORD_ORDER_DIFFERENT), r.toString());
    }
    MatchResult strict = evaluate(CONFIGS.get(0), "Nguyen", "Sa Nguyen", AccountType.PERSONAL);
    assertEquals(MatchOutcome.NO_MATCH, strict.outcome(), strict.toString());
  }

  @Test
  void lookalikesAreStillCaught() {
    // Cyrillic letters: А in the form, then о in the name.
    for (String spoof : List.of("SАRL Dupont", "SARL Dupоnt")) {
      for (MatchConfig config : CONFIGS) {
        assertEquals(MatchOutcome.NO_MATCH, evaluate(config, spoof, "Dupont", AccountType.BUSINESS).outcome(), spoof);
        assertEquals(MatchOutcome.NO_MATCH, evaluate(config, spoof, "SARL Dupont", AccountType.UNKNOWN).outcome(), spoof);
      }
    }
  }

  @Test
  void strictLegalFormRuleApplies() {
    MatchConfig strict = MatchConfig.defaults().withLegalFormMismatch(MatchOutcome.NO_MATCH);
    assertEquals(MatchOutcome.NO_MATCH, evaluate(strict, "SAS Boulangerie Martin", "SARL Boulangerie Martin", AccountType.BUSINESS).outcome());
  }

  @Test
  void ukPackIsUnchanged() {
    PayeeMatcher uk = PayeeMatcher.builder().rulePack(RulePack.classpath("uk")).build();
    MatchResult r = uk.evaluate(MatchRequest.of("Dupont", "SARL Dupont", AccountType.BUSINESS, "GB"));
    assertEquals(MatchOutcome.NO_MATCH, r.outcome(), r.toString());
  }
}
